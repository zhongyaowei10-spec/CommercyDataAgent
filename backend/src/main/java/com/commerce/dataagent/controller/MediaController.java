package com.commerce.dataagent.controller;

import com.commerce.dataagent.config.MediaProperties;
import com.commerce.dataagent.domain.dto.media.MediaSaveRequest;
import com.commerce.dataagent.domain.vo.media.MediaAssetVO;
import com.commerce.dataagent.domain.vo.media.ProductMediaVO;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.security.AnalyticsPermissions;
import com.commerce.dataagent.service.media.ImageUploadService;
import com.commerce.dataagent.service.media.MediaCleanupService;
import com.commerce.dataagent.service.media.ProductMediaService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 后台图片上传、商品关联与管理员清理入口。 */
@RestController
public class MediaController {

    private final ImageUploadService uploads;
    private final ProductMediaService productMedia;
    private final MediaCleanupService cleanup;
    private final MediaProperties properties;

    MediaController(ImageUploadService uploads, ProductMediaService productMedia,
                    MediaCleanupService cleanup, MediaProperties properties) {
        this.uploads = uploads;
        this.productMedia = productMedia;
        this.cleanup = cleanup;
        this.properties = properties;
    }

    @PostMapping("/api/admin/business/media")
    public MediaAssetVO upload(@RequestParam("file") MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw MediaFailure.invalid("请选择图片文件。");
        }
        return uploads.upload(AnalyticsPermissions.requireOperator(),
                readBounded(file.getInputStream(), properties.maxBytes()), file.getContentType());
    }

    @GetMapping("/api/admin/business/products/{productId}/media")
    public ProductMediaVO list(@PathVariable long productId) {
        return productMedia.list(productId);
    }

    @PutMapping("/api/admin/business/products/{productId}/media")
    public ProductMediaVO save(@PathVariable long productId, @RequestBody MediaSaveRequest request) {
        if (request == null) {
            throw MediaFailure.invalid("请提交图片关联。");
        }
        return productMedia.save(productId, request.revision(), request.items(),
                AnalyticsPermissions.requireOperator());
    }

    @DeleteMapping("/api/admin/media/{assetId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cleanup(@PathVariable long assetId) {
        cleanup.cleanup(assetId);
    }

    /** 限流式读取，超过上限立即拒绝，不把整个请求体读入内存。 */
    private static byte[] readBounded(InputStream input, long maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > maxBytes) {
                throw MediaFailure.invalid("图片文件大小超过 5MiB 上限。");
            }
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }
}
