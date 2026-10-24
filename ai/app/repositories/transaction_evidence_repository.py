"""Read-only 실거래 evidence lookup for the chatbot (AI-001).

Only ``apartment_transaction`` rows that are not canceled are summarized.
Prices are stored in 만 원.
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from datetime import date, datetime
from decimal import Decimal
from typing import Any


SUMMARIZE_TRANSACTIONS = """
SELECT COUNT(*) AS cnt,
       MAX(deal_date) AS latest_deal_date,
       MIN(price) AS min_price,
       MAX(price) AS max_price,
       AVG(price) AS avg_price,
       MAX(collected_at) AS collected_at
FROM apartment_transaction
WHERE apartment_id = %(apartment_id)s
  AND is_canceled = FALSE
  AND canceled_date IS NULL
  AND price IS NOT NULL
  AND deal_date >= %(since)s
  AND (%(area_min)s::numeric IS NULL OR exclusive_area >= %(area_min)s::numeric)
  AND (%(area_max)s::numeric IS NULL OR exclusive_area <= %(area_max)s::numeric)
"""

PYEONG_TO_SQM = 3.3058
AREA_TOLERANCE_SQM = 1.5
DEFAULT_PERIOD_MONTHS = 12
MAX_PERIOD_MONTHS = 60

_INTENT = re.compile(
    r"실거래|거래\s*가|거래\s*내역|매매\s*가|매매\s*(?:시세|가격)|"
    r"최근\s*거래|얼마에\s*(?:팔|거래|매매)|시세|매매\s*얼마"
)
_AREA_SQM = re.compile(r"(\d{2,3}(?:\.\d+)?)\s*(?:㎡|m2|m²|제곱미터|제곱)", re.I)
_AREA_PYEONG = re.compile(r"(\d{2})\s*평")
_PERIOD_MONTH = re.compile(r"(\d{1,2})\s*개월")
_PERIOD_YEAR = re.compile(r"(\d{1,2})\s*년")


@dataclass(frozen=True)
class TransactionQuery:
    area_min: float | None
    area_max: float | None
    period_months: int
    area_label: str | None


@dataclass(frozen=True)
class TransactionSummary:
    count: int
    latest_deal_date: date | None
    min_price: int | None
    max_price: int | None
    avg_price: int | None
    collected_at: datetime | None


def is_transaction_question(question: str) -> bool:
    return _INTENT.search(question) is not None


def parse_transaction_query(question: str) -> TransactionQuery:
    """Extract 면적(㎡·평)과 기간(개월·년) from the question, with defaults."""
    area_min = area_max = None
    area_label = None
    center: float | None = None
    sqm = _AREA_SQM.search(question)
    pyeong = _AREA_PYEONG.search(question)
    if sqm:
        center = float(sqm.group(1))
        area_label = f"전용 {center:g}㎡ 안팎"
    elif pyeong:
        center = round(int(pyeong.group(1)) * PYEONG_TO_SQM, 2)
        area_label = f"{pyeong.group(1)}평형(전용 약 {center:g}㎡) 안팎"
    if center is not None:
        area_min = round(center - AREA_TOLERANCE_SQM, 2)
        area_max = round(center + AREA_TOLERANCE_SQM, 2)

    months = DEFAULT_PERIOD_MONTHS
    if (m := _PERIOD_MONTH.search(question)):
        months = int(m.group(1))
    elif (y := _PERIOD_YEAR.search(question)):
        months = int(y.group(1)) * 12
    months = max(1, min(months, MAX_PERIOD_MONTHS))
    return TransactionQuery(area_min, area_max, months, area_label)


def summarize_transactions(
    connection: Any,
    apartment_id: int,
    since: date,
    area_min: float | None,
    area_max: float | None,
) -> TransactionSummary:
    with connection.cursor() as cursor:
        cursor.execute(
            SUMMARIZE_TRANSACTIONS,
            {
                "apartment_id": apartment_id,
                "since": since,
                "area_min": area_min,
                "area_max": area_max,
            },
        )
        row = cursor.fetchone()
    if row is None or not row[0]:
        return TransactionSummary(0, None, None, None, None, None)
    avg = row[4]
    return TransactionSummary(
        count=int(row[0]),
        latest_deal_date=row[1],
        min_price=None if row[2] is None else int(row[2]),
        max_price=None if row[3] is None else int(row[3]),
        avg_price=(
            None if avg is None else int(Decimal(avg).quantize(Decimal(1)))
        ),
        collected_at=row[5],
    )
