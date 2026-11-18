"""AI-003 photo quality benchmark: false positives and misses per label.

Labeled folder layout (each folder is optional):

    dataset/
      sharp/   clear photos that must NOT be flagged
      blurry/  expected BLURRY
      dark/    expected TOO_DARK
      bright/  expected TOO_BRIGHT
      small/   expected LOW_RESOLUTION

Usage:
    python -m app.evaluation.photo_quality_benchmark --dataset path/to/dataset
    python -m app.evaluation.photo_quality_benchmark --synthetic 40 --seed 7

The synthetic set only checks that the thresholds separate obvious cases. Use
real, non-personal field photos for the acceptance measurement.
"""

from __future__ import annotations

import argparse
import io
import json
import random
import sys
from collections.abc import Iterator, Sequence
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

from app.services.photo_quality import (
    CRITERIA_VERSION,
    PhotoQualityInputError,
    QualityIssue,
    assess_photo_quality,
)

LABEL_TO_ISSUE: dict[str, QualityIssue | None] = {
    "sharp": None,
    "blurry": QualityIssue.BLURRY,
    "dark": QualityIssue.TOO_DARK,
    "bright": QualityIssue.TOO_BRIGHT,
    "small": QualityIssue.LOW_RESOLUTION,
}
IMAGE_SUFFIXES = {".jpg", ".jpeg", ".png", ".webp"}


@dataclass(frozen=True)
class Sample:
    label: str
    name: str
    data: bytes


@dataclass
class LabelStats:
    total: int = 0
    correct: int = 0
    flagged_any: int = 0
    invalid: int = 0


def synthetic_scene(rng: random.Random, size: tuple[int, int]) -> Image.Image:
    """A textured indoor/outdoor-like scene with edges at several scales."""
    width, height = size
    base = tuple(rng.randint(90, 170) for _ in range(3))
    image = Image.new("RGB", size, base)
    draw = ImageDraw.Draw(image)
    for _ in range(rng.randint(8, 16)):
        x0, y0 = rng.randint(0, width - 20), rng.randint(0, height - 20)
        x1 = min(width, x0 + rng.randint(20, width // 2))
        y1 = min(height, y0 + rng.randint(20, height // 2))
        color = tuple(rng.randint(30, 225) for _ in range(3))
        draw.rectangle((x0, y0, x1, y1), fill=color, outline=(20, 20, 20))
    for _ in range(rng.randint(10, 25)):
        points = [
            (rng.randint(0, width), rng.randint(0, height)) for _ in range(2)
        ]
        draw.line(points, fill=tuple(rng.randint(0, 255) for _ in range(3)), width=rng.randint(1, 4))
    for _ in range(rng.randint(3, 8)):
        draw.text(
            (rng.randint(0, width - 80), rng.randint(0, height - 20)),
            "NOTICE 1203",
            fill=(10, 10, 10),
        )
    # Fine surface texture (concrete, wallpaper) so sharp images keep detail.
    noise = Image.effect_noise(size, rng.uniform(18, 30)).convert("RGB")
    return Image.blend(image, noise, 0.12)


def plain_wall_scene(rng: random.Random, size: tuple[int, int]) -> Image.Image:
    """Low-texture but sharp scene (white wall, ceiling): false-positive risk."""
    tone = rng.randint(185, 225)
    image = Image.new("RGB", size, (tone, tone, tone - 5))
    draw = ImageDraw.Draw(image)
    x = rng.randint(size[0] // 4, size[0] * 3 // 4)
    draw.line((x, 0, x, size[1]), fill=(120, 120, 120), width=3)
    draw.rectangle(
        (x + 40, size[1] // 3, x + 140, size[1] // 3 + 60),
        outline=(90, 90, 90),
        width=2,
    )
    noise = Image.effect_noise(size, 12).convert("RGB")
    return Image.blend(image, noise, 0.06)


def synthetic_samples(count_per_label: int, seed: int) -> Iterator[Sample]:
    rng = random.Random(seed)
    for index in range(count_per_label):
        size = rng.choice([(1600, 1200), (1200, 1600), (1280, 960)])
        scene = synthetic_scene(rng, size)
        yield _sample("sharp", f"scene-{index}", scene)
        if index % 4 == 0:
            yield _sample("sharp", f"wall-{index}", plain_wall_scene(rng, size))
        yield _sample(
            "blurry",
            f"blur-{index}",
            scene.filter(ImageFilter.GaussianBlur(rng.uniform(3.0, 7.0))),
        )
        yield _sample(
            "dark",
            f"dark-{index}",
            ImageEnhance.Brightness(scene).enhance(rng.uniform(0.08, 0.25)),
        )
        yield _sample(
            "bright",
            f"bright-{index}",
            ImageEnhance.Brightness(scene).enhance(rng.uniform(2.6, 4.0)),
        )
        small_side = rng.randint(200, 420)
        ratio = size[0] / size[1]
        small_size = (
            (round(small_side * ratio), small_side)
            if ratio >= 1
            else (small_side, round(small_side / ratio))
        )
        yield _sample("small", f"small-{index}", scene.resize(small_size))


def folder_samples(dataset: Path) -> Iterator[Sample]:
    for label in LABEL_TO_ISSUE:
        folder = dataset / label
        if not folder.is_dir():
            continue
        for path in sorted(folder.iterdir()):
            if path.suffix.lower() in IMAGE_SUFFIXES:
                yield Sample(label, path.name, path.read_bytes())


def evaluate(samples: Sequence[Sample] | Iterator[Sample]) -> dict:
    stats = {label: LabelStats() for label in LABEL_TO_ISSUE}
    misses: list[dict] = []
    for sample in samples:
        label_stats = stats[sample.label]
        label_stats.total += 1
        try:
            result = assess_photo_quality(sample.data)
        except PhotoQualityInputError as exc:
            label_stats.invalid += 1
            misses.append({"label": sample.label, "name": sample.name, "error": exc.code})
            continue
        expected = LABEL_TO_ISSUE[sample.label]
        if result.issues:
            label_stats.flagged_any += 1
        hit = (
            not result.issues if expected is None else expected in result.issues
        )
        if hit:
            label_stats.correct += 1
        else:
            misses.append(
                {
                    "label": sample.label,
                    "name": sample.name,
                    "issues": [issue.value for issue in result.issues],
                    "sharpness": result.metrics.sharpness,
                    "brightnessMean": result.metrics.brightness_mean,
                }
            )

    report: dict = {"criteriaVersion": CRITERIA_VERSION, "labels": {}}
    for label, label_stats in stats.items():
        if label_stats.total == 0:
            continue
        entry = {
            "total": label_stats.total,
            "correct": label_stats.correct,
            "invalid": label_stats.invalid,
        }
        if LABEL_TO_ISSUE[label] is None:
            entry["falsePositiveRate"] = round(
                label_stats.flagged_any / label_stats.total, 4
            )
        else:
            entry["detectionRate"] = round(
                label_stats.correct / label_stats.total, 4
            )
            entry["missRate"] = round(
                1 - label_stats.correct / label_stats.total, 4
            )
        report["labels"][label] = entry
    report["misses"] = misses
    return report


def _sample(label: str, name: str, image: Image.Image) -> Sample:
    buffer = io.BytesIO()
    image.save(buffer, format="JPEG", quality=90)
    return Sample(label, name, buffer.getvalue())


def main(argv: Sequence[str] | None = None) -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(description="AI-003 photo quality benchmark")
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--dataset", type=Path)
    source.add_argument("--synthetic", type=int, metavar="COUNT_PER_LABEL")
    parser.add_argument("--seed", type=int, default=7)
    arguments = parser.parse_args(argv)

    if arguments.dataset is not None:
        samples = folder_samples(arguments.dataset)
    else:
        samples = synthetic_samples(arguments.synthetic, arguments.seed)
    print(json.dumps(evaluate(samples), ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
