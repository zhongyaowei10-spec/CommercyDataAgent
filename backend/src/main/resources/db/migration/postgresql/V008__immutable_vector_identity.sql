-- 空间身份只允许创建与读取，运行账号不能修改或删除既有语义。
REVOKE UPDATE,DELETE ON knowledge.vector_spaces FROM commerce_app;
