package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.rule.agent.*;
import com.commerce.dataagent.integration.chat.ChatAgentModel;
import java.time.Clock;
import org.springframework.stereotype.Service;
/** 意图前置；调用不依赖知识版本，重试保留已固定任务。 */
@Service
public class RecognizeIntentService {
    private final ChatAgentModel model;
    private final Clock clock;
    public RecognizeIntentService(ChatAgentModel model, Clock clock) { this.model=model; this.clock=clock; }
    public void apply(AgentRunState run) {
        run.setProtocolVersion(1);
        if (run.getRetryOf() != null && run.getChatIntent() != null) { return; }
        try {
            ChatContext context = run.getChatContext(); context.setConfirmed(run.getConfirmed()); context.setPendingConditions(run.getDraft());
            context.setAsOf(run.getSqlAsOf() == null ? run.getStartedAt() : run.getSqlAsOf());
            context.setRemainingMillis(44000-AgentRunTiming.elapsedMillis(run,clock));
            ChatIntentResult intent = model.recognize(run.getQuestion(),context);
            ChatProtocolRules.validate(intent); run.setChatIntent(intent);
        } catch (RuntimeException failure) {
            run.setFailureCode("CHAT_MODEL_FORMAT_OR_UNAVAILABLE"); run.setRoute(RouteDecision.RETRYABLE_FAILURE);
            run.setMessage("意图解析暂不可用，请显式重试。");
        }
    }
}
