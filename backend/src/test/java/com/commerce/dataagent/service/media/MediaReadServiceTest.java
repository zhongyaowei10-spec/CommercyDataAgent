package com.commerce.dataagent.service.media;

import com.commerce.dataagent.domain.entity.MediaAsset;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.integration.storage.ImageStorage;
import com.commerce.dataagent.mapper.MediaAssetMapper;
import com.commerce.dataagent.mapper.ProductMediaMapper;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/** 游客只能读取已发布商品引用的图片，后台角色可读待关联图片。 */
@ExtendWith(MockitoExtension.class)
class MediaReadServiceTest {

    @Mock MediaAssetMapper assets;
    @Mock ProductMediaMapper productMedia;
    @Mock ImageStorage storage;

    @BeforeEach
    void setUp() {
        lenient().when(productMedia.publishedProduct(anyLong())).thenReturn(null);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void guestCanReadImageReferencedByPublishedProduct() throws Exception {
        when(assets.find(10L)).thenReturn(Optional.of(asset("READY_BOUND")));
        when(productMedia.publishedProduct(10L)).thenReturn(1L);
        when(storage.read("asset-10.png")).thenReturn(new byte[]{1, 2, 3});

        var content = new MediaReadService(assets, productMedia, storage).read(10L);

        assertArrayEquals(new byte[]{1, 2, 3}, content.data());
        assertEquals("image/png", content.contentType());
    }

    @Test
    void guestCannotReadUnboundImage() {
        when(assets.find(10L)).thenReturn(Optional.of(asset("READY_UNBOUND")));

        MediaFailure failure = assertThrows(MediaFailure.class,
                () -> new MediaReadService(assets, productMedia, storage).read(10L));

        assertEquals(404, failure.getStatusCode().value());
    }

    @Test
    void operatorCanReadUnboundImage() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a", null, List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        when(assets.find(10L)).thenReturn(Optional.of(asset("READY_UNBOUND")));
        when(storage.read("asset-10.png")).thenReturn(new byte[]{9});

        var content = new MediaReadService(assets, productMedia, storage).read(10L);

        assertArrayEquals(new byte[]{9}, content.data());
    }

    @Test
    void deletedImageIsNotReadableEvenForAdmin() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        when(assets.find(10L)).thenReturn(Optional.of(asset("DELETED")));

        assertThrows(MediaFailure.class, () -> new MediaReadService(assets, productMedia, storage).read(10L));
    }

    private static MediaAsset asset(String status) {
        return new MediaAsset(10L, "LOCAL", "asset-10.png", "PNG", 100, 8, 8,
                "0".repeat(64), status, 7L, null, Instant.EPOCH, Instant.EPOCH);
    }
}
