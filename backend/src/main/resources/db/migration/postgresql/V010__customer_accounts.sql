-- 顾客自助注册所需的非身份资料与凭据版本；仅追加，不改写既有迁移与种子。
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

-- 注册与登录都按 LOWER(username) 判定唯一，迁移前先确认历史账号没有仅大小写不同的重名。
-- 存在冲突时立即失败并报告，不自动重命名、不合并、不删除任何原账号。
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM commerce.accounts GROUP BY lower(username) HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION 'accounts 存在仅大小写不同的重复用户名，迁移终止；请先人工处理冲突账号后再升级。';
    END IF;
END $$;

ALTER TABLE commerce.accounts
    ADD COLUMN nickname VARCHAR(50) NULL,
    ADD COLUMN credentials_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE commerce.accounts
    ADD CONSTRAINT ck_account_credentials_version CHECK (credentials_version >= 1),
    ADD CONSTRAINT ck_account_nickname_length CHECK (nickname IS NULL OR char_length(btrim(nickname)) BETWEEN 1 AND 50);

COMMENT ON COLUMN commerce.accounts.nickname IS '顾客昵称，非身份资料，可为空';

COMMENT ON COLUMN commerce.accounts.credentials_version IS '凭据版本，修改密码时递增，用于使既有登录会话失效';
