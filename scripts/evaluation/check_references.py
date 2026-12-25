"""在已装载的各隔离模块中冻结独立参考结果；不调用应用、模型或向量服务。"""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
from run import reference, reference_columns, audit_reference


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--container",default="commerce-dataagent-postgres-1")
    parser.add_argument("--output",required=True,type=Path)
    args=parser.parse_args()
    root=Path(__file__).resolve().parents[2]
    cases=json.loads((root/"evaluation/postgresql-v1/cases.json").read_text(encoding="utf-8"))
    contracts={}
    records=[]
    fixtures={}
    for case in cases:
        module=case["fixture_module"]
        suffix=("coverage" if case["dataset_version"]=="coverage-v1" else "golden") if module=="core" else module.replace("-","_")
        schema="commerce_eval_"+suffix
        if schema not in fixtures:
            descriptor=audit_reference(args.container,schema,"SELECT descriptor FROM evaluation_facts.evaluation_dataset_manifest WHERE singleton_id=1")
            fixtures[schema]=json.loads(descriptor[0][0]) if isinstance(descriptor[0][0],str) else descriptor[0][0]
        if fixtures[schema]["dataset_version"]!=case["dataset_version"] or fixtures[schema]["fixture_module"]!=module:
            raise ValueError("模块与数据清单不一致："+schema)
        turn_contracts={}
        for index,turn in enumerate(case["turns"]):
            if turn["expected_route"]=="QUERY":
                sql=turn.get("reference_sql") or case["reference_sql"]
                rows=reference(args.container,schema,sql)
                columns=reference_columns(args.container,schema,sql)
                turn_contracts[str(index+1)]=dict(columns=columns,rows=rows,ordered=turn.get("ordered",case["ordered"]),
                    sql_sha256=hashlib.sha256(sql.encode()).hexdigest(),dataset_sha256=fixtures[schema]["sha256"])
        contracts[case["case_id"]]=turn_contracts
        records.append(dict(case_id=case["case_id"],status="REFERENCE_CHECKED" if turn_contracts else "NOT_RUN",turns_checked=len(turn_contracts)))
    payload=dict(mode="REFERENCE_ONLY",gate_status="NOT_EVALUATED",counts=dict(Counter(r["status"] for r in records)),
                 cases_sha256=hashlib.sha256(json.dumps(cases,ensure_ascii=False,sort_keys=True).encode()).hexdigest(),
                 fixtures=fixtures,contracts=contracts,records=records)
    args.output.parent.mkdir(parents=True,exist_ok=True)
    args.output.write_text(json.dumps(payload,ensure_ascii=False,indent=2,default=str)+"\n",encoding="utf-8")
    print(json.dumps(dict(mode=payload["mode"],counts=payload["counts"],turns=sum(r["turns_checked"] for r in records),gate_status=payload["gate_status"])))


if __name__=="__main__":
    main()
