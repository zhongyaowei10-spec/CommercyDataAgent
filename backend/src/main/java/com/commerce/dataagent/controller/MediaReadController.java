package com.commerce.dataagent.controller;

import com.commerce.dataagent.service.media.MediaReadService;
import com.commerce.dataagent.service.media.MediaReadService.MediaContent;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 按资产 ID 的受控图片读取，不开放存储目录或文件名。 */
@RestController
public class MediaReadController {

    private final MediaReadService media;

    MediaReadController(MediaReadService media) {
        this.media = media;
    }

    @GetMapping("/api/media/{assetId}")
    public ResponseEntity<byte[]> read(@PathVariable long assetId) {
        MediaContent content = media.read(assetId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(content.data());
    }
}
