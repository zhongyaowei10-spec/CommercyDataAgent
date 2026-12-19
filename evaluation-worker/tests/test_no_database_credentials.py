"""Worker 只做无数据库访问的语义评分，确保依赖与协议不携带数据库凭据。"""
from pathlib import Path
import re

from commerce_evaluation.protocol import ScoreRequest, ScoreResponse

ROOT = Path(__file__).parents[1]


def test_worker_dependencies_exclude_database_drivers():
    pyproject = (ROOT / "pyproject.toml").read_text("utf-8").lower()
    for driver in ("pymysql", "mysql-connector", "sqlalchemy", "psycopg", "pymongo", "redis"):
        assert driver not in pyproject


def test_worker_source_does_not_read_database_connections_or_credentials():
    pattern = re.compile(r"jdbc:|database_url|mysql|postgres|db_password|database_password|sqlalchemy", re.IGNORECASE)
    for path in (ROOT / "src").rglob("*.py"):
        text = path.read_text("utf-8")
        assert not pattern.search(text), f"{path.name} references database configuration"


def test_score_protocol_has_no_database_fields():
    request_fields = set(ScoreRequest.model_fields)
    response_fields = set(ScoreResponse.model_fields)
    forbidden = {"jdbcUrl", "databaseUrl", "dbPassword", "password", "database", "connectionString"}
    assert request_fields.isdisjoint(forbidden)
    assert response_fields.isdisjoint(forbidden)
