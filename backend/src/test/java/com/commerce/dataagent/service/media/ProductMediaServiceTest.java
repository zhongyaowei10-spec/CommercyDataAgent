package com.commerce.dataagent.service.media;

import com.commerce.dataagent.domain.dto.media.MediaSelection;
import com.commerce.dataagent.domain.entity.MediaAsset;
import com.commerce.dataagent.domain.po.ProductMediaItemPO;
import com.commerce.dataagent.domain.rule.media.MediaLimits;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.mapper.MediaAssetMapper;
import com.commerce.dataagent.mapper.ProductMediaMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 商品图片关联的核心保护：锁序、归属、修订号、位置交换与 bound_at。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProductMediaServiceTest {

    private static final MediaLimits LIMITS = new MediaLimits(5L * 1024 * 1024, 8192, 20_000_000L, 10);

    @Mock MediaAssetMapper assets;
    @Mock ProductMediaMapper productMedia;
    private ProductMediaService service;

    @BeforeEach
    void setUp() {
        service = new ProductMediaService(assets, productMedia, LIMITS);
        lenient().when(productMedia.listItems(anyLong())).thenReturn(List.of());
        lenient().when(assets.lockIds(anyCollection())).thenReturn(List.of());
        lenient().when(assets.detachAll(anyLong())).thenReturn(0);
        lenient().when(assets.bind(anyLong(), anyLong(), anyInt(), org.mockito.ArgumentMatchers.any(Instant.class)))
                .thenReturn(1);
    }

    @Test
    void savesOwnUnboundAssetAndBumpsRevision() {
        when(productMedia.lockRevision(1L)).thenReturn(3);
        when(assets.findAccountId("operator-a")).thenReturn(7L);
        when(assets.lockIds(anyCollection())).thenReturn(List.of(boundAsset(10, "READY_UNBOUND", 7, null, null)));
        when(productMedia.setPrimaryAndBump(1L, 10L, 3)).thenReturn(1);

        var result = service.save(1L, 3, List.of(new MediaSelection(10L, 0, true)), "operator-a");

        assertEquals(4, result.revision());
        assertEquals("/api/media/10", result.items().get(0).url());
        verify(assets).detachAll(1L);
        verify(assets).bind(org.mockito.ArgumentMatchers.eq(10L), org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.eq(0), org.mockito.ArgumentMatchers.any(Instant.class));
        verify(productMedia).setPrimaryAndBump(1L, 10L, 3);
    }

    @Test
    void staleRevisionIsRejectedBeforeAnyWrite() {
        when(productMedia.lockRevision(1L)).thenReturn(4);

        MediaFailure failure = assertThrows(MediaFailure.class,
                () -> service.save(1L, 3, List.of(new MediaSelection(10L, 0, true)), "operator-a"));

        assertEquals(409, failure.getStatusCode().value());
        verify(assets, never()).detachAll(anyLong());
        verify(productMedia, never()).setPrimaryAndBump(anyLong(), anyLong(), anyInt());
    }

    @Test
    void anotherOperatorsUnboundAssetIsRejected() {
        when(productMedia.lockRevision(1L)).thenReturn(1);
        when(assets.findAccountId("operator-a")).thenReturn(7L);
        when(assets.lockIds(anyCollection())).thenReturn(List.of(boundAsset(10, "READY_UNBOUND", 8, null, null)));

        MediaFailure failure = assertThrows(MediaFailure.class,
                () -> service.save(1L, 1, List.of(new MediaSelection(10L, 0, true)), "operator-a"));

        assertEquals(409, failure.getStatusCode().value());
        verify(assets, never()).detachAll(anyLong());
    }

    @Test
    void assetAlreadyBoundToAnotherProductIsRejected() {
        when(productMedia.lockRevision(1L)).thenReturn(1);
        when(assets.findAccountId("operator-a")).thenReturn(7L);
        when(assets.lockIds(anyCollection())).thenReturn(List.of(boundAsset(10, "READY_BOUND", 7, 2L, Instant.EPOCH)));

        assertThrows(MediaFailure.class,
                () -> service.save(1L, 1, List.of(new MediaSelection(10L, 0, true)), "operator-a"));
        verify(assets, never()).detachAll(anyLong());
    }

    @Test
    void moreThanTenImagesAreRejected() {
        when(productMedia.lockRevision(1L)).thenReturn(1);
        List<MediaSelection> selections = new ArrayList<>();
        for (int index = 0; index < 11; index++) {
            selections.add(new MediaSelection(index + 1, index, index == 0));
        }
        assertThrows(MediaFailure.class, () -> service.save(1L, 1, selections, "operator-a"));
    }

    @Test
    void duplicatePositionsAndMissingPrimaryAreRejected() {
        when(productMedia.lockRevision(1L)).thenReturn(1);
        assertThrows(MediaFailure.class, () -> service.save(1L, 1,
                List.of(new MediaSelection(10L, 0, true), new MediaSelection(11L, 0, false)), "operator-a"));
        assertThrows(MediaFailure.class, () -> service.save(1L, 1,
                List.of(new MediaSelection(10L, 0, false)), "operator-a"));
    }

    @Test
    void swappingPositionsAndPrimaryPreservesBoundAt() {
        Instant oldBoundAt = Instant.parse("2026-12-01T00:00:00Z");
        when(productMedia.lockRevision(1L)).thenReturn(2);
        when(assets.findAccountId("operator-a")).thenReturn(7L);
        when(productMedia.listItems(1L)).thenReturn(List.of(
                new ProductMediaItemPO(10L, "a.png", "PNG", 8, 8, 0, true),
                new ProductMediaItemPO(11L, "b.png", "PNG", 8, 8, 3, false)));
        when(assets.lockIds(anyCollection())).thenReturn(List.of(
                boundAsset(10, "READY_BOUND", 7, 1L, oldBoundAt),
                boundAsset(11, "READY_BOUND", 7, 1L, oldBoundAt)));
        when(productMedia.setPrimaryAndBump(1L, 11L, 2)).thenReturn(1);

        var result = service.save(1L, 2, List.of(
                new MediaSelection(10L, 3, false), new MediaSelection(11L, 0, true)), "operator-a");

        assertEquals(3, result.revision());
        verify(assets).bind(10L, 1L, 3, oldBoundAt);
        verify(assets).bind(11L, 1L, 0, oldBoundAt);
        verify(productMedia).clearPrimary(1L);
        verify(productMedia).setPrimaryAndBump(1L, 11L, 2);
    }

    @Test
    void emptyGalleryClearsPrimaryAndUnbindsWithoutDeletingFile() {
        when(productMedia.lockRevision(1L)).thenReturn(2);
        when(productMedia.listItems(1L)).thenReturn(List.of(
                new ProductMediaItemPO(10L, "a.png", "PNG", 8, 8, 0, true)));
        when(assets.lockIds(anyCollection())).thenReturn(List.of(
                boundAsset(10, "READY_BOUND", 7, 1L, Instant.EPOCH)));
        when(productMedia.setPrimaryAndBump(1L, null, 2)).thenReturn(1);

        var result = service.save(1L, 2, List.of(), "operator-a");

        assertEquals(0, result.items().size());
        assertEquals(3, result.revision());
        verify(assets).detachAll(1L);
        verify(productMedia).setPrimaryAndBump(1L, null, 2);
    }

    @Test
    void saveFailurePropagatesWithoutReportingSuccess() {
        when(productMedia.lockRevision(1L)).thenReturn(2);
        when(assets.lockIds(anyCollection())).thenReturn(List.of(boundAsset(10, "READY_UNBOUND", 7, null, null)));
        when(productMedia.setPrimaryAndBump(1L, 10L, 2)).thenReturn(0);

        assertThrows(MediaFailure.class,
                () -> service.save(1L, 2, List.of(new MediaSelection(10L, 0, true)), "operator-a"));
    }

    private static MediaAsset boundAsset(long id, String status, long owner, Long productId, Instant boundAt) {
        return new MediaAsset(id, "LOCAL", "asset-" + id + ".png", "PNG", 100, 8, 8,
                "0".repeat(64), status, owner, null, Instant.EPOCH, Instant.EPOCH,
                productId, productId == null ? null : 0, boundAt);
    }
}
