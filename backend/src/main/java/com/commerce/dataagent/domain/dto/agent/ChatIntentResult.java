package com.commerce.dataagent.domain.dto.agent;
import lombok.*;
import java.util.*;

/** 版本化结构协议；值仍须经过服务端校验。 */
@Data
@NoArgsConstructor
public class ChatIntentResult {
    private Integer protocolVersion;
    private ChatIntent intent;
    private ChatAction action;
    private TextOutputPreference textOutputPreference;
    private String question;
    private ConditionPatch conditionPatch = new ConditionPatch();
    private List<String> missingFields = new ArrayList<>();
}
