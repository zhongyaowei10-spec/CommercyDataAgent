package com.commerce.dataagent.domain.dto.agent;
import lombok.*;
import java.util.*;

/** 版本化结构协议；值仍须经过服务端校验。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OutputPreference {
    private boolean returnSql;
    private boolean returnQueryResult;
    private PreferenceSource source;
}
