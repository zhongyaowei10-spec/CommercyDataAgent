package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.checkout.PreviewRequest;
import com.commerce.dataagent.domain.dto.checkout.SubmissionRequest;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.domain.vo.checkout.CheckoutPreviewVO;
import com.commerce.dataagent.exception.PreviewFailure;
import com.commerce.dataagent.service.checkout.CheckoutSubmissionService;
import com.commerce.dataagent.service.checkout.PreviewService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 新结算入口：限时预览与幂等提交，旧 /api/customer/orders 保留原契约。 */
@RestController
@RequestMapping("/api/customer/checkout")
public class CheckoutController {

    private final PreviewService previews;
    private final CheckoutSubmissionService submissions;

    CheckoutController(PreviewService previews, CheckoutSubmissionService submissions) {
        this.previews = previews;
        this.submissions = submissions;
    }

    @PostMapping("/previews")
    @ResponseStatus(HttpStatus.CREATED)
    public CheckoutPreviewVO createPreview(@RequestBody PreviewRequest request, Authentication authentication) {
        return previews.create(authentication.getName(), request);
    }

    @GetMapping("/previews/{previewId}")
    public CheckoutPreviewVO preview(@PathVariable long previewId, Authentication authentication) {
        return previews.get(authentication.getName(), previewId);
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderDetailVO submit(@RequestBody SubmissionRequest request,
                                @RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
                                Authentication authentication) {
        if (request == null) {
            throw PreviewFailure.invalid("请提交结算预览与幂等键。");
        }
        String key = headerKey != null && !headerKey.isBlank() ? headerKey : request.idempotencyKey();
        return submissions.create(authentication.getName(), new SubmissionRequest(request.previewId(), key));
    }
}
