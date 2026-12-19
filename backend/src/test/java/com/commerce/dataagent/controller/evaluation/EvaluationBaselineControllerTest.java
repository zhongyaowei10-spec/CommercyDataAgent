package com.commerce.dataagent.controller.evaluation;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationBaselineActionRequest;
import com.commerce.dataagent.exception.*;
import com.commerce.dataagent.service.evaluation.EvaluationBaselineRegistryService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EvaluationBaselineControllerTest {
    @Test void reportsControlledConfigurationErrorsWithoutConnectionDetails() {
        EvaluationBaselineRegistryService registry=mock(EvaluationBaselineRegistryService.class);
        EvaluationBaselineController controller=new EvaluationBaselineController(registry);
        EvaluationBaselineActionRequest request=new EvaluationBaselineActionRequest();request.setExpectedHash("hash");request.setRuleVersion("V1");
        when(registry.register("missing","hash")).thenThrow(new IllegalArgumentException("PRIVATE_CONNECTION"));
        EvaluationFailure invalid=assertThrows(EvaluationFailure.class,()->controller.register("missing",request));
        assertEquals(400,invalid.getStatusCode().value());
        assertFalse(invalid.getBody().toString().contains("PRIVATE_CONNECTION"));
        when(registry.prepareIndexes("test","V1")).thenThrow(new IllegalStateException("PRIVATE_CONNECTION"));
        AnalyticsFailure unavailable=assertThrows(AnalyticsFailure.class,()->controller.prepare("test",request));
        assertEquals(503,unavailable.getStatusCode().value());
        assertFalse(unavailable.getBody().toString().contains("PRIVATE_CONNECTION"));
    }
}
