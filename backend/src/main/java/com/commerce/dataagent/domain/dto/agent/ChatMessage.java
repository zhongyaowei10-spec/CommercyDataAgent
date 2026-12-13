package com.commerce.dataagent.domain.dto.agent;
import lombok.*;
import java.util.*;

/** 版本化结构协议；值仍须经过服务端校验。 */
@Data
@NoArgsConstructor
public class ChatMessage {
    private String role;
    private String content;
}
