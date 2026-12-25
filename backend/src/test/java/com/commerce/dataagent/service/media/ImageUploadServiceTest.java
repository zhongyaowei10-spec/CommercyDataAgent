package com.commerce.dataagent.service.media;

import com.commerce.dataagent.domain.dto.media.MediaAssetDraft;
import com.commerce.dataagent.domain.rule.media.MediaLimits;
import com.commerce.dataagent.domain.vo.media.MediaAssetVO;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.integration.storage.ImageStorage;
import com.commerce.dataagent.mapper.MediaAssetMapper;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 上传校验、随机键与失败补偿的核心规则；文件 I/O 使用可控内存替身。 */
@ExtendWith(MockitoExtension.class)
class ImageUploadServiceTest {

    private static final MediaLimits LIMITS = new MediaLimits(5L * 1024 * 1024, 8192, 20_000_000L, 10);

    @Mock MediaAssetMapper assets;
    private FakeStorage storage;
    private ImageUploadService service;

    @BeforeEach
    void setUp() {
        storage = new FakeStorage();
        service = new ImageUploadService(assets, storage, LIMITS);
        lenient().when(assets.findAccountId("operator-a")).thenReturn(7L);
        lenient().when(assets.insert(any(MediaAssetDraft.class))).thenReturn(11L);
        lenient().when(assets.updateStatus(anyLong(), anyString(), anyString())).thenReturn(1);
    }

    @Test
    void validPngIsStoredWithServerGeneratedKeyAndMarkedReady() throws Exception {
        byte[] png = image("png", 24, 16);

        MediaAssetVO uploaded = service.upload("operator-a", png, "image/png");

        ArgumentCaptor<MediaAssetDraft> draft = ArgumentCaptor.forClass(MediaAssetDraft.class);
        verify(assets).insert(draft.capture());
        assertTrue(draft.getValue().objectKey().matches("[A-Za-z0-9_-]{36}\\.png"));
        assertEquals("PNG", draft.getValue().format());
        assertEquals(24, draft.getValue().width());
        assertEquals(16, draft.getValue().height());
        assertEquals(7L, draft.getValue().uploadedBy());
        assertEquals("/api/media/11", uploaded.url());
        assertEquals("READY_UNBOUND", uploaded.status());
        verify(assets).updateStatus(11L, "UPLOADING", "READY_UNBOUND");
        assertTrue(storage.files.containsKey(draft.getValue().objectKey()));
    }

    @Test
    void invalidContentNeverCreatesAnAssetOrAFile() {
        byte[] oversized = new byte[(int) LIMITS.maxBytes() + 1];
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".getBytes(StandardCharsets.UTF_8);

        assertThrows(MediaFailure.class, () -> service.upload("operator-a", oversized, "image/png"));
        assertThrows(MediaFailure.class, () -> service.upload("operator-a", svg, "image/svg+xml"));

        verify(assets, never()).insert(any());
        assertTrue(storage.files.isEmpty());
    }

    @Test
    void spoofedContentTypeIsRejected() throws Exception {
        MediaFailure failure = assertThrows(MediaFailure.class,
                () -> service.upload("operator-a", image("png", 8, 8), "image/jpeg"));

        assertTrue(failure.getMessage().contains("不一致"));
        verify(assets, never()).insert(any());
    }

    @Test
    void writeFailureMarksUploadFailedAndLeavesNoFile() throws Exception {
        storage.failWrite = true;

        MediaFailure failure = assertThrows(MediaFailure.class,
                () -> service.upload("operator-a", image("png", 8, 8), "image/png"));

        assertTrue(failure.getMessage().contains("写入"));
        verify(assets).markUploadFailed(eq(11L), anyString());
        verify(assets, never()).updateStatus(any(long.class), anyString(), anyString());
        assertTrue(storage.files.isEmpty());
    }

    @Test
    void promotionFailureRemovesTemporaryFileAndKeepsAssetFailed() throws Exception {
        storage.failPromote = true;

        assertThrows(MediaFailure.class, () -> service.upload("operator-a", image("png", 8, 8), "image/png"));

        verify(assets).markUploadFailed(eq(11L), anyString());
        assertTrue(storage.files.isEmpty());
    }

    private static byte[] image(String format, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, new Color(30, 120, 200).getRGB());
            }
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }

    /** 可控文件替身，模拟临时写入、原子提升与磁盘失败。 */
    private static final class FakeStorage implements ImageStorage {
        private final Map<String, byte[]> files = new HashMap<>();
        private boolean failWrite;
        private boolean failPromote;

        @Override
        public void writeTemporary(String objectKey, byte[] data) throws IOException {
            if (failWrite) {
                throw new IOException("模拟磁盘写入失败");
            }
            files.put(objectKey + ".tmp", data.clone());
        }

        @Override
        public void promote(String objectKey) throws IOException {
            if (failPromote) {
                throw new IOException("模拟原子提升失败");
            }
            byte[] data = files.remove(objectKey + ".tmp");
            if (data == null) {
                throw new IOException("临时文件不存在");
            }
            files.put(objectKey, data);
        }

        @Override
        public byte[] read(String objectKey) {
            return files.get(objectKey);
        }

        @Override
        public void delete(String objectKey) {
            files.remove(objectKey);
            files.remove(objectKey + ".tmp");
        }

        @Override
        public boolean exists(String objectKey) {
            return files.containsKey(objectKey);
        }
    }
}
