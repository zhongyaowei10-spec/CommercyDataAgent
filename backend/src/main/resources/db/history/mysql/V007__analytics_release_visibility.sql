ALTER TABLE analytics_releases ADD COLUMN activated_at TIMESTAMP(6);

-- 既有正常版本保留历史查询能力，候选只有在真正激活后才能进入经营查询。
UPDATE analytics_releases r LEFT JOIN knowledge_builds b ON b.release_version=r.version
SET r.activated_at=r.created_at
WHERE b.release_version IS NULL OR r.version=(SELECT release_version FROM analytics_active_release WHERE singleton_id=1);
