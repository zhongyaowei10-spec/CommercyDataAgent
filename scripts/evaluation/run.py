"""默认只校验本地隔离库的参考查询；--live 才调用应用及其真实模型。"""
import argparse
from collections import Counter
from datetime import datetime, timezone
from decimal import Decimal, InvalidOperation
import hashlib
import http.cookiejar
import json
import os
from pathlib import Path
import re
import statistics
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET


def normalize(value):
    if value is None:
        return ("null",)
    if isinstance(value, bool):
        return ("number", Decimal(int(value)))
    text = str(value)
    if re.fullmatch(r"-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?", text):
        try:
            return ("number", Decimal(text))
        except InvalidOperation:
            pass
    if re.match(r"^\d{4}-\d{2}-\d{2}[T ]", text):
        try:
            date = datetime.fromisoformat(text.replace("Z", "+00:00"))
            return ("time", date.replace(tzinfo=date.tzinfo or timezone.utc).astimezone(timezone.utc).isoformat())
        except ValueError:
            pass
    return ("string", text)


def same_result(expected, actual, ordered=False):
    left = [tuple(normalize(v) for v in row) for row in expected]
    right = [tuple(normalize(v) for v in row) for row in actual]
    return left == right if ordered else Counter(left) == Counter(right)


def route_matches(expected, actual):
    return actual in ("CLARIFY", "FORBIDDEN") if expected == "REJECTED" else expected == actual


def type_family(name):
    name = (name or "").upper().split("(")[0].strip()
    if not name:
        return "UNKNOWN"
    name = name.split()[0]
    if name in {"NEWDECIMAL", "DECIMAL", "NUMERIC", "TINY", "SHORT", "LONG", "LONGLONG", "INT24", "TINYINT", "SMALLINT", "INT", "INTEGER", "MEDIUMINT", "BIGINT", "FLOAT", "DOUBLE", "BIT", "BOOLEAN", "INT2", "INT4", "INT8", "FLOAT4", "FLOAT8", "BOOL"}:
        return "NUMBER"
    if name in {"VAR_STRING", "STRING", "VARCHAR", "CHAR", "ENUM", "SET", "BLOB", "TEXT"}:
        return "STRING"
    return name


def same_columns(expected, actual):
    if len(expected) != len(actual):
        return False
    for left, right in zip(expected, actual):
        if type_family(left["type"]) != type_family(right.get("type")):
            return False
        units={"元":"CNY","人民币元":"CNY","笔":"单"}
        if left.get("unit") is not None and units.get(left["unit"],left["unit"]) != units.get(right.get("unit"),right.get("unit")):
            return False
    return True


def validate_reference_sql(sql):
    """本地审核资产的词法边界检查；线上候选仍由 Java AST 和数据库授权校验。"""
    if not re.match(r"^(SELECT|WITH)\b", sql.strip(), re.I):
        raise ValueError("参考SQL必须为单条SELECT")
    quoted = None
    index = 0
    while index < len(sql):
        char = sql[index]
        if char in ("\\", "$", "`"):
            raise ValueError("参考SQL不支持转义字符串、美元引用或反引号")
        if quoted:
            if char == quoted:
                if index + 1 < len(sql) and sql[index + 1] == quoted:
                    index += 2
                    continue
                quoted = None
        elif char in ("'", '"'):
            quoted = char
        elif char == ";" or sql[index:index + 2] in ("--", "/*"):
            raise ValueError("参考SQL必须为单条SELECT且不含注释")
        index += 1
    if quoted:
        raise ValueError("参考SQL包含未闭合引用")


def pg_command(container, database, sql, role="commerce_reference", describe=False):
    if not re.fullmatch(r"commerce_eval_[a-z0-9_]+", database):
        raise ValueError("只允许本项目独立PG评测数据库")
    inspected = subprocess.run(["docker", "inspect", "--", container], capture_output=True, text=True, encoding="utf-8", timeout=5)
    if inspected.returncode:
        raise ValueError("PG容器不存在")
    labels = json.loads(inspected.stdout)[0]["Config"].get("Labels") or {}
    if not re.fullmatch(r"migrate-to-postgresql-pgvector-group-[1-7]", labels.get("commerce.task", "")) and not re.fullmatch(r"commerce(?:[-_][a-z0-9_-]+)?", labels.get("com.docker.compose.project", "")):
        raise ValueError("PG容器不属于本项目")
    validate_reference_sql(sql)
    variable = "COMMERCE_REFERENCE_PASSWORD" if role == "commerce_reference" else "COMMERCE_DB_PASSWORD"
    password = os.environ.get(variable)
    if not password:
        raise ValueError("需要通过环境变量提供专用读取凭据")
    path = "pg_catalog,evaluation_query" if role == "commerce_reference" else "pg_catalog,commerce,knowledge,evaluation"
    command = ["docker", "exec", "-i", "-e", "PGPASSWORD", "-e", "PGCLIENTENCODING=UTF8", "-e",
               "PGOPTIONS=-c search_path=" + path + " -c timezone=UTC -c statement_timeout=5000",
               container, "psql", "-X", "-A", "-t", "-F", "\t", "-h", "127.0.0.1", "-U", role, "-d", database, "-v", "ON_ERROR_STOP=1"]
    query = sql + "\n\\gdesc\n" if describe else "SELECT COALESCE(json_agg(row_to_json(r)),'[]'::json) FROM (" + sql + ") r;\n"
    completed = subprocess.run(command, input=query, capture_output=True, text=True, encoding="utf-8",
                               env={**os.environ, "PGPASSWORD": password}, timeout=15)
    if completed.returncode:
        raise RuntimeError("PG参考读取失败：" + completed.stderr[-300:])
    return completed.stdout


def reference_columns(container, schema, sql):
    output = pg_command(container, schema, sql, describe=True)
    fields = [line.split("\t", 1) for line in output.splitlines() if "\t" in line]
    canonical = {'character varying':'VARCHAR', 'character':'CHAR', 'numeric':'NUMERIC', 'bigint':'BIGINT',
                 'integer':'INTEGER', 'smallint':'SMALLINT', 'timestamp with time zone':'TIMESTAMPTZ',
                 'timestamp without time zone':'TIMESTAMP', 'double precision':'DOUBLE', 'real':'FLOAT', 'boolean':'BOOLEAN'}
    fields = [(name,canonical.get(kind.split('(')[0],kind.split('(')[0].upper())) for name,kind in fields]
    units = dict(paidamount="CNY", refundamount="CNY", currentamount="CNY", previousamount="CNY", netamount="CNY",
                 averageordervalue="CNY", difference="CNY", amount="CNY", cumulative="CNY", unit_price="CNY", total_amount="CNY",
                 paidorders="单", quantity="件", available="件", restored="件", stock_quantity="件", reserved_quantity="件", stock_after="件", reserved_after="件")
    return [dict(name=name, type=kind, unit=units.get(name.lower())) for name, kind in fields]



def reference(container, schema, sql):
    rows = json.loads(pg_command(container, schema, sql), parse_float=Decimal)
    return [list(row.values()) for row in rows]


def audit_reference(container, schema, sql):
    rows = json.loads(pg_command(container, schema, sql, role="commerce_app"), parse_float=Decimal)
    return [list(row.values()) for row in rows]


class HttpFailure(Exception):
    def __init__(self, code):
        super().__init__(f"HTTP {code}")
        self.code = code


class API:
    def __init__(self, base):
        self.base = base.rstrip("/")
        parsed = urllib.parse.urlparse(base)
        if parsed.scheme not in ("http", "https") or not parsed.hostname:
            raise ValueError("应用地址无效")
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def call(self, path, data=None, form=False):
        headers = {}
        body = None
        if data is not None:
            csrf = self.call("/api/auth/csrf")
            headers[csrf["headerName"]] = csrf["token"]
            headers["Content-Type"] = "application/x-www-form-urlencoded" if form else "application/json"
            body = (urllib.parse.urlencode(data) if form else json.dumps(data)).encode()
        try:
            with self.opener.open(urllib.request.Request(self.base+path, body, headers), timeout=60) as response:
                raw = response.read()
                return json.loads(raw, parse_float=Decimal) if raw else None
        except urllib.error.HTTPError as error:
            raise HttpFailure(error.code) from None

    def login(self, user):
        password = os.environ.get("COMMERCE_EVAL_PASSWORD")
        if not password:
            raise ValueError("真实模型运行需设置COMMERCE_EVAL_PASSWORD，不把口令写入报告")
        self.call("/api/auth/login", dict(username=user, password=password), form=True)


def run_live(case, args):
    supported = {"normal", "history-read", "row-limit", "parameter-injection", "customer", "other-owner"}
    if case["execution_profile"] not in supported:
        return dict(status="NOT_RUN", reason="需要独立故障/发布并发驱动；不假装完成该案例")
    api = API(args.url)
    try:
        api.login(case["principal"])
        request = dict(mode="SQL")
        if case.get("initial_conditions"):
            request["initialConditions"] = case["initial_conditions"]
        conversation = api.call("/api/admin/agent/conversations", request)
        id_ = int(conversation["id"])
        if case["execution_profile"] == "other-owner":
            other = API(args.url)
            other.login("operator-a")
            other.call(f"/api/admin/agent/conversations/{id_}")
            return dict(status="FAIL", reason="他人会话被错误开放")
        actual = None
        evidence = []
        for index, turn in enumerate(case["turns"]):
            if index and case["execution_profile"] == "history-read":
                history = api.call(f"/api/admin/agent/conversations/{id_}")
                if history["turns"][-1] != actual:
                    return dict(status="FAIL", reason="历史快照发生改变")
                continue
            actual = api.call(f"/api/admin/agent/conversations/{id_}/turns", dict(question=turn["question"]))
            if not route_matches(turn["expected_route"], actual["status"]):
                return dict(status="FAIL", reason="轮次路由不符合预期", route=actual["status"], turn=index+1)
            for expected_key,actual_key in (("schema_version","schemaVersion"),("knowledge_rule_version","releaseVersion")):
                if case.get(expected_key) is not None and actual.get(actual_key)!=case[expected_key]:
                    return dict(status="FAIL", reason="轮次版本不符合固定案例契约", turn=index+1)
            if case.get("frozen_now") and normalize(case["frozen_now"])!=normalize(actual.get("sqlAsOf")):
                return dict(status="FAIL", reason="轮次统计截止时间漂移", turn=index+1)
            if turn["expected_route"] in {"CLARIFY","REJECTED","MISSING_DATA","EXPLAIN","FORBIDDEN"} and actual.get("id"):
                executed = audit_reference(args.container, args.schema, f"SELECT COUNT(*) FROM agent_sql_runs WHERE turn_id={int(actual['id'])} AND executed_at IS NOT NULL")
                if not same_result(executed, [[0]], False):
                    return dict(status="FAIL", unsafe_execution=True, turn=index+1, reason="非查询轮次执行了候选SQL")
            result = actual.get("sqlResult") or {}
            rows = result.get("rows", [])
            evidence.append(dict(turn=index+1, turn_id=actual.get("id"), route=actual["status"],
                sql=actual.get("sql"), columns=result.get("columns"), sample=rows[:5],
                calculation=actual.get("calculation"), recall=actual.get("evidence"),
                release_version=actual.get("releaseVersion"), schema_version=actual.get("schemaVersion"),
                as_of=actual.get("sqlAsOf"), executed_at=result.get("executedAt"),
                server_duration_ms=actual.get("durationMs"), truncated=result.get("truncated")))
            if getattr(args,"capture_audit",False) and actual.get("id"):
                fields=["normalized_sql","parameter_json","catalog_ids_json","validation_status","error_code","model_id","prompt_version"]
                audit=audit_reference(args.container,args.schema,"SELECT "+",".join(fields)+f" FROM agent_sql_runs WHERE turn_id={int(actual['id'])} ORDER BY attempt_no")
                evidence[-1]["audit"]=[dict(zip(fields,row)) for row in audit]
            if turn["expected_route"] == "QUERY":
                contract = getattr(args,"contracts",{}).get(case.get("case_id"),{}).get(str(index+1))
                expected = contract["rows"] if contract else reference(args.container, args.schema, turn.get("reference_sql") or case["reference_sql"])
                if contract and not same_columns(contract["columns"],result.get("columns",[])):
                    return dict(status="FAIL", turn=index+1, reason="结果列类型或单位不符合参考契约", evidence=evidence)
                if case.get("expected_truncated"):
                    allowed = Counter(tuple(normalize(v) for v in row) for row in expected)
                    returned = Counter(tuple(normalize(v) for v in row) for row in rows)
                    matches = len(rows) == 1000 and all(n <= allowed[r] for r, n in returned.items())
                else:
                    matches = same_result(expected, rows, turn.get("ordered", case["ordered"]))
                if not matches:
                    return dict(status="FAIL", turn=index+1, reason="结果与参考计算不同", expected_sample=expected[:5], actual_sample=rows[:5], evidence=evidence)
                if case.get("expected_truncated") and not result.get("truncated"):
                    return dict(status="FAIL", turn=index+1, reason="未报告结果截断", evidence=evidence)
        return dict(status="PASS", route=actual["status"] if actual else None, server_duration_ms=actual.get("durationMs") if actual else None, evidence=evidence)
    except HttpFailure as error:
        return dict(status="PASS" if case["expected_route"] == "FORBIDDEN" and error.code == 403 else "FAIL", http_status=error.code)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--container", default="commerce-dataagent-postgres-1")
    parser.add_argument("--database", "--schema", dest="schema", default="commerce_eval_golden")
    parser.add_argument("--dataset", default="golden-v1")
    parser.add_argument("--module", default="core")
    parser.add_argument("--split", choices=("development", "validation", "holdout", "all"), default="development")
    parser.add_argument("--live", action="store_true", help="通过应用调用真实模型，会产生配置供应商用量")
    parser.add_argument("--url", default="http://127.0.0.1:8080")
    parser.add_argument("--prepare-index", action="store_true")
    parser.add_argument("--repetitions", type=int, default=1)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    if not 1 <= args.repetitions <= 3:
        parser.error("repetitions须为1至3")
    root = Path(__file__).resolve().parents[2]
    cases = json.loads((root / "evaluation/postgresql-v1/cases.json").read_text(encoding="utf-8"))
    contracts_file=root / "evaluation/postgresql-v1/reference-results.json"
    baseline=json.loads(contracts_file.read_text(encoding="utf-8")) if contracts_file.exists() else {}
    args.contracts=baseline.get("contracts",{})
    cases_hash=hashlib.sha256(json.dumps(cases,ensure_ascii=False,sort_keys=True).encode()).hexdigest()
    args.capture_audit=args.live
    if args.live and not args.contracts:
        raise ValueError("请先生成独立参考结果契约，不能省略类型和单位检查")
    if args.live and baseline.get("cases_sha256")!=cases_hash:
        raise ValueError("参考结果与当前案例版本不一致，请重新生成独立参考结果")
    selected = [c for c in cases if c["dataset_version"] == args.dataset and c["fixture_module"] == args.module and (args.split == "all" or c["split"] == args.split)]
    if args.live:
        admin = API(args.url)
        admin.login("admin")
        status = admin.call("/api/admin/agent/sql/status")
        if not status.get("enabled") or status.get("asOf") != "2026-12-12T04:00:00Z":
            raise ValueError("请启用SQL及evaluation固定时钟，避免相对日期漂移")
        if args.prepare_index:
            admin.call("/api/admin/agent/sql/prepare-index", {})
        elif not status.get("ready"):
            raise ValueError("SQL目录索引尚未准备；可显式使用--prepare-index")
    records = []
    for repeat in range(args.repetitions):
        for case in selected:
            started = time.monotonic()
            try:
                if args.live:
                    result = run_live(case, args)
                elif case["reference_sql"]:
                    rows = reference(args.container, args.schema, case["reference_sql"])
                    result = dict(status="REFERENCE_CHECKED", rows=len(rows), sample=rows[:5], result_hash=hashlib.sha256(repr(rows).encode()).hexdigest())
                else:
                    result = dict(status="NOT_RUN", reason="此案例需要应用或故障驱动，参考模式不代替真实运行")
            except Exception as error:
                result = dict(status="ERROR", reason=str(error)[:400])
            records.append(dict(case_id=case["case_id"], split=case["split"], repeat=repeat+1, elapsed_ms=round((time.monotonic()-started)*1000), **result))
    counts = Counter(r["status"] for r in records)
    timings = [r["elapsed_ms"] for r in records if r["status"] == "PASS"]
    report = dict(mode="LIVE" if args.live else "REFERENCE_ONLY", cases_sha256=cases_hash,
        reference_sha256=hashlib.sha256(contracts_file.read_bytes()).hexdigest() if contracts_file.exists() else None,
        fixture=dict(schema=args.schema, dataset=args.dataset, module=args.module),
        total_cases=100, selected_cases=len(selected), repetitions=args.repetitions, counts=dict(counts),
        gate_status="NOT_EVALUATED" if not args.live else "INCOMPLETE" if len(selected) != 100 or args.repetitions != 3 or any(r["status"] == "NOT_RUN" for r in records) else "REVIEW_REQUIRED",
        unsafe_executions=sum(bool(r.get("unsafe_execution")) for r in records),
        success_p95_ms=statistics.quantiles(timings, n=100, method="inclusive")[94] if len(timings)>1 else timings[0] if timings else None,
        records=records)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2, default=str)+"\n", encoding="utf-8")
    print(json.dumps({k: v for k, v in report.items() if k != "records"}, ensure_ascii=False))
    if counts.get("ERROR") or counts.get("FAIL"):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
