package com.commerce.dataagent.domain.dto.checkout;

/** 预览请求；acceptPriceChanges 表示顾客显式接受当前价，excludeInvalid 表示剔除当前失效条目。 */
public record PreviewRequest(long addressId, boolean acceptPriceChanges, boolean excludeInvalid) {

    public PreviewRequest(long addressId, boolean acceptPriceChanges) {
        this(addressId, acceptPriceChanges, false);
    }
}
