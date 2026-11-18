"""AI-003 photo quality check: blur, low light, overexposure, low resolution.

The check is a cheap CPU heuristic that runs before caption generation. A
low-quality verdict never judges what the photo shows; it only tells the app to
offer "retake or use as is" and tells the caption step not to state anything
as certain.
"""

from __future__ import annotations

import io
import warnings
from dataclasses import dataclass, field
from enum import StrEnum

import numpy as np
from PIL import Image, UnidentifiedImageError

CRITERIA_VERSION = "photo-quality-v1"

# Field photos are capped at 10 MiB by the backend media policy.
MAX_IMAGE_BYTES = 10 * 1024 * 1024
# Refuse decompression bombs well before Pillow's own warning threshold.
# 25 MP covers current phone cameras' default output.
MAX_IMAGE_PIXELS = 25_000_000
# Metrics are computed on a copy whose long side is at most this many pixels so
# the blur score does not depend on the camera resolution.
ANALYSIS_LONG_SIDE = 1024
# Only the formats the backend accepts for field photos are decoded.
_FORMATS = ("JPEG", "PNG", "WEBP")
_HIGH_DEPTH_MODES = {"I", "F", "I;16", "I;16B", "I;16L", "I;16N"}
_EXIF_ORIENTATION = 0x0112
_ORIENTATION_TRANSPOSE = {
    2: Image.Transpose.FLIP_LEFT_RIGHT,
    3: Image.Transpose.ROTATE_180,
    4: Image.Transpose.FLIP_TOP_BOTTOM,
    5: Image.Transpose.TRANSPOSE,
    6: Image.Transpose.ROTATE_270,
    7: Image.Transpose.TRANSVERSE,
    8: Image.Transpose.ROTATE_90,
}
_SWAPS_AXES = {5, 6, 7, 8}


class QualityIssue(StrEnum):
    BLURRY = "BLURRY"
    TOO_DARK = "TOO_DARK"
    TOO_BRIGHT = "TOO_BRIGHT"
    LOW_RESOLUTION = "LOW_RESOLUTION"


class QualityVerdict(StrEnum):
    OK = "OK"
    RETAKE_RECOMMENDED = "RETAKE_RECOMMENDED"


class CaptionPolicy(StrEnum):
    """How the caption step (AI-004) may describe this photo."""

    NORMAL = "NORMAL"
    # Only tentative wording ("~처럼 보임") or "판독 불가"; no definitive facts.
    UNCERTAIN_ONLY = "UNCERTAIN_ONLY"


class PhotoQualityInputError(ValueError):
    """The bytes are not a usable image (corrupt, too large, unsupported)."""

    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code


@dataclass(frozen=True)
class PhotoQualityThresholds:
    min_short_side: int = 480
    # 99.9th percentile of |Laplacian| on the analysis-size grayscale image.
    # A percentile of the strongest edges (instead of the global variance)
    # keeps sharp low-texture scenes such as plain walls from being flagged.
    min_sharpness: float = 20.0
    max_dark_mean: float = 45.0
    max_dark_pixel_ratio: float = 0.85
    max_bright_pixel_ratio: float = 0.55
    max_bright_mean: float = 230.0
    dark_pixel_level: int = 35
    bright_pixel_level: int = 245


DEFAULT_THRESHOLDS = PhotoQualityThresholds()


@dataclass(frozen=True)
class PhotoQualityMetrics:
    width: int
    height: int
    brightness_mean: float
    dark_pixel_ratio: float
    bright_pixel_ratio: float
    sharpness: float


@dataclass(frozen=True)
class PhotoQualityResult:
    verdict: QualityVerdict
    issues: tuple[QualityIssue, ...]
    caption_policy: CaptionPolicy
    metrics: PhotoQualityMetrics
    criteria_version: str = CRITERIA_VERSION
    notes: tuple[str, ...] = field(default_factory=tuple)


def assess_photo_quality(
    image_bytes: bytes,
    thresholds: PhotoQualityThresholds = DEFAULT_THRESHOLDS,
) -> PhotoQualityResult:
    gray, width, height = _load_analysis_gray(image_bytes)

    brightness_mean = float(gray.mean())
    dark_ratio = float((gray < thresholds.dark_pixel_level).mean())
    bright_ratio = float((gray > thresholds.bright_pixel_level).mean())
    sharpness = _edge_sharpness(gray)

    issues: list[QualityIssue] = []
    notes: list[str] = []
    too_dark = (
        brightness_mean < thresholds.max_dark_mean
        or dark_ratio > thresholds.max_dark_pixel_ratio
    )
    too_bright = (
        brightness_mean > thresholds.max_bright_mean
        or bright_ratio > thresholds.max_bright_pixel_ratio
    )
    if too_dark:
        issues.append(QualityIssue.TOO_DARK)
    if too_bright:
        issues.append(QualityIssue.TOO_BRIGHT)
    if sharpness < thresholds.min_sharpness:
        if too_dark or too_bright:
            # Exposure problems flatten edges, so the blur score is unreliable.
            notes.append("BLUR_NOT_JUDGED_EXPOSURE")
        else:
            issues.append(QualityIssue.BLURRY)
    if min(width, height) < thresholds.min_short_side:
        issues.append(QualityIssue.LOW_RESOLUTION)

    verdict = (
        QualityVerdict.RETAKE_RECOMMENDED if issues else QualityVerdict.OK
    )
    return PhotoQualityResult(
        verdict=verdict,
        issues=tuple(issues),
        caption_policy=(
            CaptionPolicy.UNCERTAIN_ONLY if issues else CaptionPolicy.NORMAL
        ),
        metrics=PhotoQualityMetrics(
            width=width,
            height=height,
            brightness_mean=round(brightness_mean, 2),
            dark_pixel_ratio=round(dark_ratio, 4),
            bright_pixel_ratio=round(bright_ratio, 4),
            sharpness=round(sharpness, 2),
        ),
        notes=tuple(notes),
    )


def _load_analysis_gray(image_bytes: bytes) -> tuple[np.ndarray, int, int]:
    """Decode to a small grayscale array plus the displayed width/height.

    Grayscale conversion and downscaling happen before the EXIF rotation so a
    large photo is never held in memory as more than one full-size copy.
    """
    if not image_bytes:
        raise PhotoQualityInputError("EMPTY_IMAGE", "image body is empty")
    if len(image_bytes) > MAX_IMAGE_BYTES:
        raise PhotoQualityInputError(
            "IMAGE_TOO_LARGE",
            f"image must be at most {MAX_IMAGE_BYTES} bytes",
        )
    try:
        with warnings.catch_warnings():
            warnings.simplefilter("error", Image.DecompressionBombWarning)
            image = Image.open(io.BytesIO(image_bytes), formats=_FORMATS)
            width, height = image.size
            if width * height > MAX_IMAGE_PIXELS:
                raise PhotoQualityInputError(
                    "IMAGE_TOO_LARGE",
                    f"image must be at most {MAX_IMAGE_PIXELS} pixels",
                )
            orientation = image.getexif().get(_EXIF_ORIENTATION, 1)
            if image.format == "JPEG":
                # Let libjpeg decode at a reduced scale straight to grayscale.
                image.draft("L", (ANALYSIS_LONG_SIDE, ANALYSIS_LONG_SIDE))
            image.load()
            gray = _downscale(_to_gray(image))
            transpose = _ORIENTATION_TRANSPOSE.get(orientation)
            if transpose is not None:
                gray = gray.transpose(transpose)
    except PhotoQualityInputError:
        raise
    except (
        UnidentifiedImageError,
        OSError,
        SyntaxError,
        ValueError,
        TypeError,
        KeyError,
        Image.DecompressionBombWarning,
        Image.DecompressionBombError,
    ) as exc:
        raise PhotoQualityInputError(
            "INVALID_IMAGE",
            "image could not be decoded",
        ) from exc
    if orientation in _SWAPS_AXES:
        width, height = height, width
    return np.asarray(gray, dtype=np.float32), width, height


def _to_gray(image: Image.Image) -> Image.Image:
    if image.mode in _HIGH_DEPTH_MODES:
        # convert("L") clips 16-bit/float values; rescale to 0..255 instead.
        values = np.asarray(image, dtype=np.float32)
        if image.mode.startswith("I;16"):
            values = values / 257.0
        else:
            peak = float(values.max()) if values.size else 0.0
            if peak > 255.0:
                values = values * (255.0 / peak)
        return Image.fromarray(np.clip(values, 0, 255).astype(np.uint8))
    return image.convert("L")


def _downscale(gray: Image.Image) -> Image.Image:
    long_side = max(gray.size)
    if long_side <= ANALYSIS_LONG_SIDE:
        return gray
    scale = ANALYSIS_LONG_SIDE / long_side
    return gray.resize(
        (
            max(1, round(gray.width * scale)),
            max(1, round(gray.height * scale)),
        ),
        Image.Resampling.BILINEAR,
    )


def _edge_sharpness(gray: np.ndarray) -> float:
    """99.9th percentile of the absolute Laplacian.

    Known limit: blur along a single direction (camera shake) keeps edges in
    the other direction sharp and can pass this check.
    """
    if gray.shape[0] < 3 or gray.shape[1] < 3:
        return 0.0
    center = gray[1:-1, 1:-1]
    laplacian = (
        gray[:-2, 1:-1]
        + gray[2:, 1:-1]
        + gray[1:-1, :-2]
        + gray[1:-1, 2:]
        - 4.0 * center
    )
    return float(np.percentile(np.abs(laplacian), 99.9))
