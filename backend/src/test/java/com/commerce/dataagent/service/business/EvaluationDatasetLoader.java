package com.commerce.dataagent.service.business;

/** 固定PG评测夹具只在任务专用数据库初始化，不修改已有基线。 */
final class EvaluationDatasetLoader {
    private EvaluationDatasetLoader() { }
    static String load(String module) throws Exception {
        return com.commerce.dataagent.service.evaluation.PgEvaluationTestSupport.preparedFixture(module);
    }
}
