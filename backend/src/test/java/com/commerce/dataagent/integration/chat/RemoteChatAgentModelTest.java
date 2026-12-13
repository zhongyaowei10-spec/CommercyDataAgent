package com.commerce.dataagent.integration.chat;
import com.commerce.dataagent.domain.dto.agent.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
class RemoteChatAgentModelTest {
    @Test void strictProtocolAndIndependentChatThroughHttp() throws Exception {
        AtomicReference<String> content = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = JsonMapper.builder().build().writeValueAsBytes(Map.of("id","test","object","chat.completion","created",0,"model","test",
                "choices",List.of(Map.of("index",0,"message",Map.of("role","assistant","content",content.get()),"finish_reason","stop"))));
            exchange.getResponseHeaders().add("Content-Type","application/json"); exchange.sendResponseHeaders(200,response.length);
            exchange.getResponseBody().write(response); exchange.close();
        });
        server.start();
        try {
            RemoteChatAgentModel model = new RemoteChatAgentModel("http://127.0.0.1:"+server.getAddress().getPort()+"/v1", "test", "test", false);
            ChatContext context = new ChatContext();
            for (String[] row : List.of(new String[]{"你好","CHAT","CHAT"}, new String[]{"SQL是什么","CHAT","CHAT"},
                    new String[]{"解释退款按哪天算","BUSINESS","EXPLAIN"},new String[]{"本周实付多少","BUSINESS","QUERY"},
                    new String[]{"帮我生成本周实付SQL","SQL_GENERATION","GENERATE_SQL"},new String[]{"销售额","BUSINESS","CLARIFY"})) {
                content.set("{\"protocolVersion\":1,\"intent\":\""+row[1]+"\",\"action\":\""+row[2]+"\",\"textOutputPreference\":\"AUTO\",\"question\":\""+row[0]+"\",\"conditionPatch\":{},\"missingFields\":[]}");
                assertEquals(ChatAction.valueOf(row[2]),model.recognize(row[0],context).getAction());
            }
            String valid=content.get();
            for(String malformed:List.of(valid.replace("\"protocolVersion\":1","\"protocolVersion\":1.5"),
                    valid.replace("\"intent\":\"BUSINESS\"","\"intent\":1"),
                    valid.replace("\"conditionPatch\":{}","\"conditionPatch\":{\"newTopic\":\"true\"}"))) {
                content.set(malformed);assertThrows(RuntimeException.class,()->model.recognize("销售额",context));
            }
            content.set(valid);
            RemoteChatAgentModel nativeModel=new RemoteChatAgentModel("http://127.0.0.1:"+server.getAddress().getPort()+"/v1","test","test",true);
            nativeModel.recognize("销售额",context);
            tools.jackson.databind.JsonNode request=JsonMapper.builder().build().readTree(body.get());
            assertEquals("json_schema",request.get("response_format").get("type").asText());
            assertTrue(request.get("response_format").get("json_schema").get("strict").booleanValue());
            assertTrue(body.get().contains("protocolVersion")); assertTrue(body.get().contains("changedFields"));
            for (String bad : List.of("{}", "{\"protocolVersion\":2}", "{\"protocolVersion\":1,\"intent\":\"UNKNOWN\"}", "{", "```json\n{}\n```", "prefix {}")) {
                content.set(bad); assertThrows(RuntimeException.class, () -> model.recognize("你好",context));
            }
            content.set("你好，我可以帮你解释业务和查询数据。");
            assertEquals(content.get(),model.reply("你好",context));
            assertFalse(body.get().contains("SqlAgentTask"));
        } finally { server.stop(0); }
    }
    @Test void providerFailureIsControlled() {
        assertThrows(RuntimeException.class, () -> new RemoteChatAgentModel("", "", "", false).recognize("你好", new ChatContext()));
    }
}
