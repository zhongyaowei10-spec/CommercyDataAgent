"""用环境配置的真实评判模型抽检中文口径解释，仅输出脱敏评分与声明。"""
import asyncio
import json
import os
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from commerce_evaluation.config import engine_version, judge_config_document, judge_config_hash, load_settings
from commerce_evaluation.protocol import ScoreRequest
from commerce_evaluation.scoring import RagasFaithfulnessScorer

SAMPLES = [
    {
        "name": "supported-refund-rule",
        "question": "退款金额按哪一天统计？",
        "response": "退款金额按退款成功事件的发生时间统计，统计区间按北京时间划分。",
        "retrievedContexts": [
            "退款金额以退款成功事件发生时间归属。",
            "统计区间使用北京时间，起点包含、终点不包含。",
        ],
    },
    {
        "name": "partially-supported-paid-rule",
        "question": "本周实付金额是多少？",
        "response": "本周实付金额为318元，统计已支付订单，退款也计入实付金额。",
        "retrievedContexts": [
            "实付金额按成功支付事件金额汇总，退款不计入实付金额。",
            "统计区间按北京时间解释。",
        ],
    },
    {
        "name": "unsupported-conversion-claim",
        "question": "本周转化率是多少？",
        "response": "本周转化率是25%，来自访问日志统计。",
        "retrievedContexts": ["转化率数据当前不可用，不能计算转化率。"],
    },
]


async def main():
    settings = load_settings()
    scorer = RagasFaithfulnessScorer(settings)
    records = []
    for index, sample in enumerate(SAMPLES, start=1):
        request = ScoreRequest(
            protocolVersion=1,
            runId="calibration",
            sampleId=f"cal-{index}",
            attemptId=f"attempt-{index}",
            metricId="faithfulness",
            metricVersion="1",
            question=sample["question"],
            response=sample["response"],
            retrievedContexts=sample["retrievedContexts"],
            judgeConfigId=settings.config_id,
        )
        try:
            outcome = await scorer.score(request)
            records.append({
                "name": sample["name"],
                "status": outcome.status,
                "score": outcome.score,
                "reason": outcome.reason,
                "claims": [{"statement": c.statement, "supported": c.supported} for c in outcome.claims],
            })
        except Exception as error:
            records.append({"name": sample["name"], "status": "ERROR", "errorType": type(error).__name__})
    print(json.dumps({
        "engineVersion": engine_version(),
        "judgeConfig": judge_config_document(settings),
        "judgeConfigHash": judge_config_hash(settings),
        "judgeBaseHost": settings.base_url.split("//")[-1].split("/")[0] if settings.base_url else "default",
        "records": records,
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    asyncio.run(main())
