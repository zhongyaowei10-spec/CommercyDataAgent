package com.commerce.dataagent.integration.chat;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.sql.SqlProtocolRules;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RemoteSqlIntentModelTest {
    @Test void rejectsUnknownVersionAndCandidateOnNonReadyBranch() {
        SqlAgentResult result=new SqlAgentResult();result.setProtocolVersion(1);result.setStatus(SqlGenerationStatus.READY);
        assertThrows(IllegalArgumentException.class,()->SqlProtocolRules.validateResult(result));
        result.setProtocolVersion(2);result.setStatus(SqlGenerationStatus.CLARIFY);result.setCandidate(new SqlCandidate());
        assertThrows(IllegalArgumentException.class,()->SqlProtocolRules.validateResult(result));
        result.setCandidate(null);assertDoesNotThrow(()->SqlProtocolRules.validateResult(result));
    }

    @Test void httpRejectsScalarParametersAndWrappedOutput() throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> content=new java.util.concurrent.atomic.AtomicReference<>();
        com.sun.net.httpserver.HttpServer server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions",exchange->{
            exchange.getRequestBody().readAllBytes();
            byte[] response=tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsBytes(java.util.Map.of("id","test","object","chat.completion","created",0,"model","test",
                "choices",java.util.List.of(java.util.Map.of("index",0,"message",java.util.Map.of("role","assistant","content",content.get()),"finish_reason","stop"))));
            exchange.getResponseHeaders().add("Content-Type","application/json");exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);exchange.close();
        });server.start();
        try {
            RemoteSqlIntentModel model=new RemoteSqlIntentModel("http://127.0.0.1:"+server.getAddress().getPort()+"/v1","test","test",false);
            SqlModelInput input=new SqlModelInput(2,new SqlAgentTask(),null,java.util.List.of(),java.util.List.of(),java.util.List.of(),3000, SqlLoopState.Phase.INITIAL,
                    java.util.List.of(SqlToolRequest.BUSINESS, SqlToolRequest.SCHEMA), java.util.List.of(), null);
            String valid="{\"protocolVersion\":2,\"status\":\"READY\",\"candidate\":{\"sql\":\"SELECT id FROM q_orders WHERE id=?\",\"parameters\":[{\"type\":\"LONG\",\"value\":\"7\"}],\"columns\":[],\"metricChecks\":[]},\"missingFields\":[],\"evidence\":[],\"failureCode\":null,\"toolRequests\":[]}";
            content.set(valid);assertEquals(SqlGenerationStatus.READY,model.generate(input).getStatus());
            String tool = """
                {"protocolVersion":2,"status":"NEED_TOOL","candidate":null,"missingFields":[],"evidence":[],"failureCode":null,
                 "toolRequests":[{"requestId":"b","name":"searchBusinessKnowledge","arguments":{"query":"实付","types":["FIELD_DEFINITION"]}},
                 {"requestId":"s","name":"describeAuthorizedSchema","arguments":{"tables":["q_orders"],"columns":[]}}]}
                """;
            content.set(tool);
            assertEquals("NEED_TOOL", model.generate(input).getStatus().name());
            for (String invalid : java.util.List.of(
                    tool.replace("NEED_TOOL", "READY"),
                    tool.replace("\"candidate\":null", "\"candidate\":{\"sql\":\"SELECT 1\",\"parameters\":[],\"columns\":[],\"metricChecks\":[]}"),
                    tool.replace("\"query\":", "\"releaseVersion\":\"V2\",\"query\":"),
                    tool.replace("\"types\":", "\"topK\":\"3\",\"types\":"),
                    tool.replace("\"evidence\":[]", "\"evidence\":[{}]"),
                    valid.replace("\"protocolVersion\":2", "\"protocolVersion\":1"),
                    valid.replace("\"toolRequests\":[]", "\"extra\":true,\"toolRequests\":[]"),
                    valid.replace("\"value\":\"7\"", "\"value\":\"7\",\"unknown\":true"),
                    valid.replace("\"columns\":[]", "\"columns\":null"),
                    tool.replace("\"types\":[\"FIELD_DEFINITION\"]", "\"types\":[null]"),
                    tool.replace("\"query\":\"实付\"", "\"query\":\"实付\",\"query\":\"重写\""),
                    valid.substring(0, valid.length()-1))) {
                content.set(invalid);
                assertThrows(RuntimeException.class, () -> model.generate(input), invalid);
            }
            content.set(valid.replace("[{\"type\":\"LONG\",\"value\":\"7\"}]","[7]"));
            assertThrows(RuntimeException.class,()->model.generate(input));
            content.set("```json\n"+valid+"\n```");assertThrows(RuntimeException.class,()->model.generate(input));
        } finally{server.stop(0);}
    }
}
