package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.domain.entity.*;
import com.commerce.dataagent.mapper.*;
import java.sql.*;
import java.util.UUID;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** 在独立临时schema升级V013存量轮次；业务数据仍通过测试Mapper准备和读取。 */
@EnabledIfEnvironmentVariable(named="COMMERCE_BUSINESS_IT",matches="true")
class ChatSqlMigrationUpgradeTest {
    @Test void upgradeRetainsOldTurnsAllowsChatAndKeepsForeignKey() throws Exception {
        String port=System.getenv().getOrDefault("COMMERCE_BUSINESS_MYSQL_PORT","13319");
        String base="jdbc:mysql://127.0.0.1:"+port+"/";
        String schema="chat_upgrade_"+UUID.randomUUID().toString().replace("-","");
        String url=base+schema+"?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
        try(Connection root=DriverManager.getConnection(base,"root","root-test");Statement ddl=root.createStatement()) {
            ddl.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");
            try {
                Flyway.configure().dataSource(url,"root","root-test").locations("classpath:db/migration","classpath:db/demo").target("013").load().migrate();
                Configuration config=new Configuration(new Environment("upgrade",new JdbcTransactionFactory(),new UnpooledDataSource("com.mysql.cj.jdbc.Driver",url,"root","root-test")));
                config.addMapper(AgentConversationMapper.class);config.addMapper(ChatSqlFixtureMapper.class);
                SqlSessionFactory factory=new SqlSessionFactoryBuilder().build(config);
                long conversationId;long legacyId;
                try(SqlSession session=factory.openSession(true)) {
                    AgentConversationMapper mapper=session.getMapper(AgentConversationMapper.class);
                    AgentConversation conversation=new AgentConversation();conversation.setOwnerId(3L);conversation.setMode("METRIC");conversation.setInitialJson("{}");conversation.setConfirmedJson("{}");mapper.create(conversation);conversationId=conversation.getId();
                    AgentTurn legacy=turn(conversationId,"V1","QUERY");mapper.insertTurn(legacy);legacyId=legacy.getId();
                }
                Flyway.configure().dataSource(url,"root","root-test").locations("classpath:db/migration","classpath:db/demo").load().migrate();
                try(SqlSession session=factory.openSession(true)) {
                    AgentConversationMapper mapper=session.getMapper(AgentConversationMapper.class);ChatSqlFixtureMapper fixture=session.getMapper(ChatSqlFixtureMapper.class);
                    assertEquals("V1",mapper.turn(conversationId,legacyId).getReleaseVersion());
                    mapper.insertTurn(turn(conversationId,null,"CHAT"));assertEquals(2,mapper.turns(conversationId).size());
                    assertEquals("YES",fixture.nullableRelease());assertEquals(1,fixture.releaseForeignKeys());
                    assertThrows(org.apache.ibatis.exceptions.PersistenceException.class,()->mapper.insertTurn(turn(conversationId,"MISSING","QUERY")));
                }
            } finally {
                // 只删除本测试刚创建的UUID schema，不触碰commerce或其他测试/日常数据库。
                if(!schema.matches("chat_upgrade_[a-f0-9]{32}")){throw new IllegalStateException("临时schema身份无效。");}
                ddl.execute("DROP DATABASE "+schema);
            }
        }
    }
    private AgentTurn turn(long conversation,String version,String status) {
        AgentTurn turn=new AgentTurn();turn.setConversationId(conversation);turn.setRunId(UUID.randomUUID().toString());turn.setQuestion("迁移验收");turn.setReleaseVersion(version);turn.setStatus(status);turn.setDurationMs(0);turn.setSnapshotJson("{}");return turn;
    }
}
