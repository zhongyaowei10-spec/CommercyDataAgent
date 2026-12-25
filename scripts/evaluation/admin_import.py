"""将既有评测资产转换为后台草稿导入包，不访问数据库、模型或知识索引。"""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path


def digest(value):
    return hashlib.sha256(json.dumps(value, ensure_ascii=False, sort_keys=True).encode()).hexdigest()


def bind_literals(sql):
    """只将单引号字面量改成绑定值，保留标识符和其他语法交给 Java AST 预检。"""
    output = []
    parameters = []
    index = 0
    while index < len(sql):
        if sql[index] == "`":
            end = index + 1
            while end < len(sql):
                if sql[end] == "`":
                    if end + 1 < len(sql) and sql[end + 1] == "`":
                        end += 2
                        continue
                    break
                end += 1
            if end == len(sql):
                raise ValueError("unclosed identifier")
            output.append(sql[index:end + 1])
            index = end + 1
            continue
        if sql[index] != "'":
            output.append(sql[index])
            index += 1
            continue
        index += 1
        value = []
        while index < len(sql):
            char = sql[index]
            if char == chr(92):
                raise ValueError("backslash literals require explicit review")
            if char == "'":
                if index + 1 < len(sql) and sql[index + 1] == "'":
                    value.append("'")
                    index += 2
                    continue
                break
            value.append(char)
            index += 1
        if index == len(sql):
            raise ValueError("unclosed SQL literal")
        output.append("?")
        parameters.append({"type": "STRING", "value": "".join(value)})
        index += 1
    return "".join(output), parameters


def build_import(cases, references):
    if len({c["case_id"].lower() for c in cases}) != len(cases):
        raise ValueError("duplicate case identifiers")
    if references["cases_sha256"] != digest(cases):
        raise ValueError("reference results belong to another case asset")
    fixtures = {(f["dataset_version"], f["fixture_module"]): f for f in references["fixtures"].values()}
    grouped = {}
    for case in cases:
        dataset = case["dataset_version"]
        module = case["fixture_module"]
        rule = case["knowledge_rule_version"]
        key = (dataset, module, rule)
        if key not in grouped:
            grouped[key] = {"name": "/".join(key), "ruleVersion": rule,
                            "changeReason": "导入既有评测资产，待管理员审核", "cases": []}
        fixture = fixtures.get((dataset, module))
        review = ["LEGACY_IMPORT_REVIEW"]
        if len(case["turns"]) > 1:
            review.append("MULTI_TURN")
        if case.get("execution_profile", "normal") != "normal":
            review.append("FAULT_PROFILE")
        first = case["turns"][0]
        definition = {"mode": "FULL_AGENT", "knowledgeVersion": rule,
                      "schemaVersion": case["schema_version"],
                      "tags": [case["business_domain"], module, case["difficulty"]],
                      "sourceCase": case, "reviewRequired": review}
        if fixture:
            definition["baseline"] = {"id": dataset + "/" + module, "hash": fixture["sha256"],
                                      "asOf": case["frozen_now"], "timeZone": "Asia/Shanghai"}
        else:
            review.append("MISSING_BASELINE")
        contract = references["contracts"].get(case["case_id"], {}).get("1")
        sql = first.get("reference_sql") or case.get("reference_sql")
        if first["expected_route"] == "QUERY":
            if contract:
                if hashlib.sha256(sql.encode()).hexdigest() != contract["sql_sha256"]:
                    raise ValueError("reference SQL differs from frozen contract: " + case["case_id"])
                if not fixture or fixture["sha256"] != contract["dataset_sha256"]:
                    raise ValueError("reference data differs from frozen baseline: " + case["case_id"])
                bound_sql, parameters = bind_literals(sql)
                definition["reference"] = {"sql": bound_sql, "parameters": parameters, "columns": contract["columns"],
                                           "rows": contract["rows"], "ordered": contract["ordered"],
                                           "scale": 2, "roundingMode": "HALF_UP"}
                review.append("ROUNDING_REVIEW")
            else:
                review.append("MISSING_REFERENCE")
        grouped[key]["cases"].append({"caseKey": case["case_id"], "question": first["question"],
                                      "expectedBehavior": first["expected_route"],
                                      "split": case["split"].upper(), "definition": definition})
    return {"formatVersion": 1, "sourceCasesHash": digest(cases),
            "datasets": list(grouped.values()),
            "splitCounts": dict(Counter(c["split"] for c in cases))}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cases", type=Path, default=Path("evaluation/postgresql-v1/cases.json"))
    parser.add_argument("--references", type=Path, default=Path("evaluation/postgresql-v1/reference-results.json"))
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    output = build_import(json.loads(args.cases.read_text("utf-8")),
                          json.loads(args.references.read_text("utf-8")))
    if any(sample.get("definition", {}).get("sourceCase", {}).get("dialect") == "POSTGRESQL"
           for dataset in output["datasets"] for sample in dataset["cases"]) or "postgresql-v1" in args.cases.parts:
        from postgres_assets import apply_pg_review
        apply_pg_review(output)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
