"""AI-003 photo quality check tests."""

import io
import random

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from PIL import Image, ImageEnhance, ImageFilter

from app.api import photo_quality as photo_quality_api
from app.evaluation.photo_quality_benchmark import (
    evaluate,
    plain_wall_scene,
    synthetic_samples,
    synthetic_scene,
)
from app.services import photo_quality
from app.services.photo_quality import (
    CRITERIA_VERSION,
    CaptionPolicy,
    PhotoQualityInputError,
    QualityIssue,
    QualityVerdict,
    assess_photo_quality,
)


def _jpeg(image: Image.Image, **save_options) -> bytes:
    buffer = io.BytesIO()
    image.save(buffer, format="JPEG", quality=90, **save_options)
    return buffer.getvalue()


@pytest.fixture()
def scene() -> Image.Image:
    return synthetic_scene(random.Random(1), (1600, 1200))


def test_sharp_photo_is_ok_and_allows_normal_caption(scene: Image.Image) -> None:
    result = assess_photo_quality(_jpeg(scene))

    assert result.verdict == QualityVerdict.OK
    assert result.issues == ()
    assert result.caption_policy == CaptionPolicy.NORMAL
    assert result.criteria_version == CRITERIA_VERSION
    assert (result.metrics.width, result.metrics.height) == (1600, 1200)


def test_sharp_plain_wall_is_not_flagged_as_blurry() -> None:
    wall = plain_wall_scene(random.Random(2), (1600, 1200))

    result = assess_photo_quality(_jpeg(wall))

    assert QualityIssue.BLURRY not in result.issues


def test_blurry_photo_recommends_retake_and_uncertain_caption(
    scene: Image.Image,
) -> None:
    blurred = scene.filter(ImageFilter.GaussianBlur(5))

    result = assess_photo_quality(_jpeg(blurred))

    assert result.verdict == QualityVerdict.RETAKE_RECOMMENDED
    assert result.issues == (QualityIssue.BLURRY,)
    assert result.caption_policy == CaptionPolicy.UNCERTAIN_ONLY


def test_dark_photo_is_flagged_without_double_counting_blur(
    scene: Image.Image,
) -> None:
    dark = ImageEnhance.Brightness(scene).enhance(0.1)

    result = assess_photo_quality(_jpeg(dark))

    assert QualityIssue.TOO_DARK in result.issues
    assert QualityIssue.BLURRY not in result.issues


def test_overexposed_photo_is_flagged(scene: Image.Image) -> None:
    bright = ImageEnhance.Brightness(scene).enhance(3.5)

    result = assess_photo_quality(_jpeg(bright))

    assert QualityIssue.TOO_BRIGHT in result.issues


def test_small_photo_is_flagged_as_low_resolution(scene: Image.Image) -> None:
    small = scene.resize((400, 300))

    result = assess_photo_quality(_jpeg(small))

    assert QualityIssue.LOW_RESOLUTION in result.issues


def test_exif_orientation_is_applied_before_measuring(scene: Image.Image) -> None:
    exif = Image.Exif()
    exif[0x0112] = 6  # rotate 90 degrees when displayed

    result = assess_photo_quality(_jpeg(scene, exif=exif))

    assert (result.metrics.width, result.metrics.height) == (1200, 1600)


@pytest.mark.parametrize(
    ("data", "code"),
    [
        (b"", "EMPTY_IMAGE"),
        (b"not an image", "INVALID_IMAGE"),
    ],
)
def test_unreadable_input_raises_input_error(data: bytes, code: str) -> None:
    with pytest.raises(PhotoQualityInputError) as error:
        assess_photo_quality(data)

    assert error.value.code == code


def test_oversized_pixel_count_is_rejected(
    monkeypatch: pytest.MonkeyPatch,
    scene: Image.Image,
) -> None:
    monkeypatch.setattr(photo_quality, "MAX_IMAGE_PIXELS", 1000)

    with pytest.raises(PhotoQualityInputError) as error:
        assess_photo_quality(_jpeg(scene))

    assert error.value.code == "IMAGE_TOO_LARGE"


def test_disallowed_format_is_rejected_even_if_decodable(
    scene: Image.Image,
) -> None:
    buffer = io.BytesIO()
    scene.save(buffer, format="TIFF")

    with pytest.raises(PhotoQualityInputError) as error:
        assess_photo_quality(buffer.getvalue())

    assert error.value.code == "INVALID_IMAGE"


def test_truncated_jpeg_is_invalid(scene: Image.Image) -> None:
    data = _jpeg(scene)

    with pytest.raises(PhotoQualityInputError) as error:
        assess_photo_quality(data[: len(data) // 2])

    assert error.value.code == "INVALID_IMAGE"


def test_rgba_and_palette_png_are_measured(scene: Image.Image) -> None:
    for mode in ("RGBA", "P"):
        buffer = io.BytesIO()
        scene.convert(mode).save(buffer, format="PNG")

        result = assess_photo_quality(buffer.getvalue())

        assert result.verdict == QualityVerdict.OK, mode


def test_16bit_png_is_rescaled_not_clipped(scene: Image.Image) -> None:
    import numpy as np

    values = np.asarray(scene.convert("L"), dtype=np.uint16) * 257
    buffer = io.BytesIO()
    Image.fromarray(values).save(buffer, format="PNG")

    result = assess_photo_quality(buffer.getvalue())

    assert QualityIssue.TOO_BRIGHT not in result.issues
    assert 60 < result.metrics.brightness_mean < 200


def test_tiny_image_is_low_resolution_without_crashing() -> None:
    buffer = io.BytesIO()
    Image.new("RGB", (2, 2), (128, 128, 128)).save(buffer, format="PNG")

    result = assess_photo_quality(buffer.getvalue())

    assert QualityIssue.LOW_RESOLUTION in result.issues
    assert result.metrics.sharpness == 0.0


def test_synthetic_benchmark_has_no_false_positives_or_misses() -> None:
    report = evaluate(list(synthetic_samples(count_per_label=8, seed=7)))

    labels = report["labels"]
    assert labels["sharp"]["falsePositiveRate"] == 0.0
    for label in ("blurry", "dark", "bright", "small"):
        assert labels[label]["missRate"] == 0.0, report["misses"]


@pytest.fixture()
def client() -> TestClient:
    app = FastAPI()
    app.include_router(photo_quality_api.router)
    return TestClient(app)


def test_api_returns_verdict_metrics_and_version(
    client: TestClient,
    scene: Image.Image,
) -> None:
    response = client.post(
        "/internal/v1/photos/quality",
        content=_jpeg(scene.filter(ImageFilter.GaussianBlur(5))),
        headers={"Content-Type": "image/jpeg"},
    )

    assert response.status_code == 200
    body = response.json()
    assert body["verdict"] == "RETAKE_RECOMMENDED"
    assert body["issues"] == ["BLURRY"]
    assert body["captionPolicy"] == "UNCERTAIN_ONLY"
    assert body["criteriaVersion"] == CRITERIA_VERSION
    assert set(body["metrics"]) == {
        "width",
        "height",
        "brightnessMean",
        "darkPixelRatio",
        "brightPixelRatio",
        "sharpness",
    }


def test_api_rejects_unsupported_content_type(client: TestClient) -> None:
    response = client.post(
        "/internal/v1/photos/quality",
        content=b"%PDF-1.7",
        headers={"Content-Type": "application/pdf"},
    )

    assert response.status_code == 415
    assert response.json()["detail"]["code"] == "UNSUPPORTED_MEDIA_TYPE"


def test_api_maps_undecodable_image_to_422(client: TestClient) -> None:
    response = client.post(
        "/internal/v1/photos/quality",
        content=b"not an image",
        headers={"Content-Type": "image/png"},
    )

    assert response.status_code == 422
    assert response.json()["detail"]["code"] == "INVALID_IMAGE"


def test_api_rejects_mislabeled_format(
    client: TestClient,
    scene: Image.Image,
) -> None:
    buffer = io.BytesIO()
    scene.save(buffer, format="GIF")

    response = client.post(
        "/internal/v1/photos/quality",
        content=buffer.getvalue(),
        headers={"Content-Type": "image/jpeg"},
    )

    assert response.status_code == 422
    assert response.json()["detail"]["code"] == "INVALID_IMAGE"


def test_api_rejects_body_over_limit(
    monkeypatch: pytest.MonkeyPatch,
    client: TestClient,
) -> None:
    monkeypatch.setattr(photo_quality_api, "MAX_IMAGE_BYTES", 10)

    response = client.post(
        "/internal/v1/photos/quality",
        content=b"x" * 64,
        headers={"Content-Type": "image/jpeg"},
    )

    assert response.status_code == 413
    assert response.json()["detail"]["code"] == "IMAGE_TOO_LARGE"
