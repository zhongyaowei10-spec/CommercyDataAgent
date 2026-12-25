-- 故意失败，验证 Flyway 不留下部分结构或成功版本。
CREATE TABLE commerce.failed_initialization(id integer);
SELECT 1 / 0;
