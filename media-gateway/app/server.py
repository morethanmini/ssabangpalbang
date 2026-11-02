"""uvicorn 진입점: `uvicorn app.server:app`. 설정은 환경변수에서 읽는다."""

from app.main import create_app

app = create_app()
