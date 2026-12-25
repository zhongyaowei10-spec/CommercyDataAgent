package com.commerce.dataagent.service.media;

import com.commerce.dataagent.domain.entity.MediaAsset;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.integration.storage.ImageStorage;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 清理只在无引用时置 DELETING，删文件失败必须显式恢复状态。 */
@ExtendWith(MockitoExtension.class)
class MediaCleanupServiceTest {

    @Mock MediaCleanupTransactionService transactions;
    @Mock ImageStorage storage;
    private MediaCleanupService service;

    @BeforeEach
    void setUp() {
        service = new MediaCleanupService(transactions, storage);
        authenticate("ROLE_ADMIN");
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void unreferencedAssetIsDeletedAfterStatusIsCommitted() throws Exception {
        when(transactions.begin(10L)).thenReturn(asset("READY_UNBOUND"));

        service.cleanup(10L);

        verify(storage).delete("asset-10.png");
        verify(transactions).finish(10L);
        verify(transactions, never()).restore(10L, "READY_UNBOUND");
    }

    @Test
    void fileDeletionFailureRestoresPreviousStatus() throws Exception {
        when(transactions.begin(10L)).thenReturn(asset("READY_UNBOUND"));
        org.mockito.Mockito.doThrow(new IOException("模拟删除失败")).when(storage).delete("asset-10.png");

        MediaFailure failure = assertThrows(MediaFailure.class, () -> service.cleanup(10L));

        assertEquals(409, failure.getStatusCode().value());
        verify(transactions).restore(10L, "READY_UNBOUND");
        verify(transactions, never()).finish(10L);
    }

    @Test
    void operatorCannotCleanupImages() {
        authenticate("ROLE_OPERATOR");

        MediaFailure failure = assertThrows(MediaFailure.class, () -> service.cleanup(10L));

        assertEquals(failure.getStatusCode().value(), 400);
        verify(transactions, never()).begin(10L);
    }

    private static void authenticate(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a", null, List.of(new SimpleGrantedAuthority(role))));
    }

    private static MediaAsset asset(String status) {
        return new MediaAsset(10L, "LOCAL", "asset-10.png", "PNG", 100, 8, 8,
                "0".repeat(64), status, 7L, null, Instant.EPOCH, Instant.EPOCH);
    }
}
