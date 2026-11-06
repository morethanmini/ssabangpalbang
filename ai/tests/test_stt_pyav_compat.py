"""faster-whisper 1.2.x decodes audio with av.open(..., metadata_errors="ignore").

PyAV 19 removed that keyword, so an ai image built without the av pin in requirements.txt fails every
transcription with TypeError (production warm-up reported MODEL_NOT_READY on 2026-11-05).
"""
import io
from pathlib import Path

import pytest
from packaging.requirements import Requirement

REQUIREMENTS = Path(__file__).resolve().parents[1] / "requirements.txt"


def test_installed_pyav_accepts_the_keyword_faster_whisper_passes():
    av = pytest.importorskip("av")
    try:
        av.open(io.BytesIO(b""), mode="r", metadata_errors="ignore")
    except TypeError as error:
        pytest.fail(f"PyAV {av.__version__} rejected av.open(metadata_errors=...): {error}")
    except av.error.FFmpegError:
        pass  # empty bytes are not audio; the keyword itself was accepted


def test_requirements_pin_pyav_to_a_version_with_metadata_errors():
    pins = [Requirement(line.split("#")[0].strip())
            for line in REQUIREMENTS.read_text(encoding="utf-8").splitlines()
            if line.split("#")[0].strip()]
    av_pins = [r for r in pins if r.name.lower() == "av"]
    assert len(av_pins) == 1, "ai/requirements.txt must pin av (faster-whisper only declares av>=11)"
    assert "18.1.0" in av_pins[0].specifier
    assert "19.0.0" not in av_pins[0].specifier
