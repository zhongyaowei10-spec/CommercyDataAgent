package com.commerce.dataagent.integration.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 模拟结果只能由服务端配置控制，顾客不能提交成功/失败开关。 */
@Component
public class SimulatedFundsGateway {
    private final boolean failPayment;
    private final boolean failRefund;
    public SimulatedFundsGateway(@Value("${commerce.simulation.payment-failure:false}") boolean failPayment,
                                 @Value("${commerce.simulation.refund-failure:false}") boolean failRefund) {
        this.failPayment=failPayment; this.failRefund=failRefund;
    }
    public boolean succeeds(String event) { return "PAYMENT".equals(event) ? !failPayment : !failRefund; }
}
