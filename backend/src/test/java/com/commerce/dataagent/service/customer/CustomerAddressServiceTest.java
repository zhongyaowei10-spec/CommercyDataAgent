package com.commerce.dataagent.service.customer;

import com.commerce.dataagent.domain.dto.customer.AddressRequest;
import com.commerce.dataagent.domain.entity.CustomerAddress;
import com.commerce.dataagent.domain.vo.customer.CustomerAddressVO;
import com.commerce.dataagent.exception.CustomerFailure;
import com.commerce.dataagent.mapper.AccountMapper;
import com.commerce.dataagent.mapper.CustomerAddressMapper;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 地址簿归属、数量上限、默认唯一与修订保护规则。 */
class CustomerAddressServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-21T00:00:00Z");

    private final AccountMapper accounts = mock(AccountMapper.class);
    private final CustomerAddressMapper addresses = mock(CustomerAddressMapper.class);
    private final CustomerAddressService service = new CustomerAddressService(accounts, addresses);

    @Test
    void firstAddressBecomesDefaultWithoutClearingAnythingElse() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.countOwned(1L)).thenReturn(0);
        when(addresses.insert(1L, "张小橙", "13800138000", "深圳市南山区 1 号", true)).thenReturn(9L);
        when(addresses.findOwned(9L, 1L)).thenReturn(address(9L, 1L, true, 1));

        CustomerAddressVO created = service.create("customer-a",
                new AddressRequest(" 张小橙 ", "13800138000", "深圳市南山区 1 号", false, null));

        assertTrue(created.isDefault());
        verify(addresses, never()).clearDefault(anyLong());
    }

    @Test
    void explicitDefaultReplacesPreviousDefault() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.countOwned(1L)).thenReturn(2);
        when(addresses.insert(eq(1L), anyString(), anyString(), anyString(), eq(true))).thenReturn(10L);
        when(addresses.findOwned(10L, 1L)).thenReturn(address(10L, 1L, true, 1));

        CustomerAddressVO created = service.create("customer-a",
                new AddressRequest("张小橙", "13800138000", "深圳市南山区 2 号", true, null));

        assertTrue(created.isDefault());
        verify(addresses).clearDefault(1L);
    }

    @Test
    void nonDefaultAddressKeepsExistingDefault() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.countOwned(1L)).thenReturn(1);
        when(addresses.insert(eq(1L), anyString(), anyString(), anyString(), eq(false))).thenReturn(11L);
        when(addresses.findOwned(11L, 1L)).thenReturn(address(11L, 1L, false, 1));

        CustomerAddressVO created = service.create("customer-a",
                new AddressRequest("张小橙", "13800138000", "深圳市南山区 3 号", null, null));

        assertFalse(created.isDefault());
        verify(addresses, never()).clearDefault(anyLong());
    }

    @Test
    void addressCountIsCappedAndInvalidFieldsAreRejectedBeforeAnyWrite() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.countOwned(1L)).thenReturn(20);

        CustomerFailure limit = assertThrows(CustomerFailure.class, () -> service.create("customer-a",
                new AddressRequest("张小橙", "13800138000", "深圳市南山区 1 号", null, null)));
        assertEquals(409, limit.getStatusCode().value());

        assertThrows(CustomerFailure.class, () -> service.create("customer-a",
                new AddressRequest("  ", "13800138000", "深圳市南山区 1 号", null, null)));
        assertThrows(CustomerFailure.class, () -> service.create("customer-a",
                new AddressRequest("张小橙", "1380013800a", "深圳市南山区 1 号", null, null)));
        assertThrows(CustomerFailure.class, () -> service.create("customer-a",
                new AddressRequest("张小橙", "13800138000", "  ", null, null)));
        assertThrows(CustomerFailure.class, () -> service.create("customer-a", null));
        verify(addresses, never()).insert(anyLong(), anyString(), anyString(), anyString(), anyBoolean());
    }

    @Test
    void updateRequiresCurrentRevisionAndOwnedAddress() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.findOwned(9L, 1L)).thenReturn(address(9L, 1L, true, 2));
        when(addresses.updateContent(9L, 1L, "张小橙", "13800138000", "深圳市南山区 9 号", 2)).thenReturn(1);
        when(addresses.updateContent(9L, 1L, "张小橙", "13800138000", "深圳市南山区 9 号", 1)).thenReturn(0);

        CustomerAddressVO updated = service.update("customer-a", 9L,
                new AddressRequest("张小橙", "13800138000", "深圳市南山区 9 号", null, 2));
        assertEquals(2, updated.revision());

        CustomerFailure conflict = assertThrows(CustomerFailure.class, () -> service.update("customer-a", 9L,
                new AddressRequest("张小橙", "13800138000", "深圳市南山区 9 号", null, 1)));
        assertEquals(409, conflict.getStatusCode().value());

        assertThrows(CustomerFailure.class, () -> service.update("customer-a", 9L,
                new AddressRequest("张小橙", "13800138000", "深圳市南山区 9 号", null, null)));
    }

    @Test
    void anotherCustomersAddressIsNotFoundAndNeverWritten() {
        when(accounts.lockCustomerId("customer-b")).thenReturn(Optional.of(2L));
        when(addresses.findOwned(9L, 2L)).thenReturn(null);

        assertThrows(CustomerFailure.class, () -> service.update("customer-b", 9L,
                new AddressRequest("张小橙", "13800138000", "深圳市南山区 9 号", null, 1)));
        assertThrows(CustomerFailure.class, () -> service.setDefault("customer-b", 9L));
        verify(addresses, never()).updateContent(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyInt());
        verify(addresses, never()).markDefault(anyLong(), anyLong());
    }

    @Test
    void deletingDefaultAddressReselectsFirstRemainingByCreationOrder() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.findOwned(9L, 1L)).thenReturn(address(9L, 1L, true, 1));
        when(addresses.deleteOwned(9L, 1L, 1)).thenReturn(1);
        when(addresses.listOwned(1L)).thenReturn(List.of(address(7L, 1L, false, 1), address(8L, 1L, false, 1)));

        service.delete("customer-a", 9L, 1);

        verify(addresses).markDefault(7L, 1L);
    }

    @Test
    void deletingLastDefaultAddressLeavesNoDefault() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.findOwned(9L, 1L)).thenReturn(address(9L, 1L, true, 1));
        when(addresses.deleteOwned(9L, 1L, 1)).thenReturn(1);
        when(addresses.listOwned(1L)).thenReturn(List.of());

        service.delete("customer-a", 9L, 1);

        verify(addresses, never()).markDefault(anyLong(), anyLong());
    }

    @Test
    void deletingNonDefaultAddressKeepsDefaultUntouched() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.findOwned(8L, 1L)).thenReturn(address(8L, 1L, false, 1));
        when(addresses.deleteOwned(8L, 1L, 1)).thenReturn(1);

        service.delete("customer-a", 8L, 1);

        verify(addresses, never()).markDefault(anyLong(), anyLong());
    }

    @Test
    void deleteWithStaleRevisionIsRejected() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.findOwned(9L, 1L)).thenReturn(address(9L, 1L, true, 3));
        when(addresses.deleteOwned(9L, 1L, 1)).thenReturn(0);

        CustomerFailure conflict = assertThrows(CustomerFailure.class, () -> service.delete("customer-a", 9L, 1));

        assertEquals(409, conflict.getStatusCode().value());
        verify(addresses, never()).markDefault(anyLong(), anyLong());
    }

    @Test
    void settingDefaultClearsPreviousDefaultAndKeepsContentRevision() {
        when(accounts.lockCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.findOwned(8L, 1L)).thenReturn(address(8L, 1L, false, 4), address(8L, 1L, true, 4));

        CustomerAddressVO updated = service.setDefault("customer-a", 8L);

        assertTrue(updated.isDefault());
        assertEquals(4, updated.revision());
        verify(addresses).clearDefault(1L);
        verify(addresses).markDefault(8L, 1L);
    }

    @Test
    void listOnlyReadsOwnAddresses() {
        when(accounts.findCustomerId("customer-a")).thenReturn(Optional.of(1L));
        when(addresses.listOwned(1L)).thenReturn(List.of(address(7L, 1L, true, 1)));

        List<CustomerAddressVO> list = service.list("customer-a");

        assertEquals(1, list.size());
        assertEquals(7L, list.get(0).id());
        verify(addresses).listOwned(1L);
    }

    @Test
    void unknownOrNonCustomerAccountCannotReachAddresses() {
        when(accounts.findCustomerId("ghost")).thenReturn(Optional.empty());
        when(accounts.lockCustomerId("ghost")).thenReturn(Optional.empty());

        assertThrows(CustomerFailure.class, () -> service.list("ghost"));
        assertThrows(CustomerFailure.class, () -> service.create("ghost",
                new AddressRequest("张小橙", "13800138000", "深圳市南山区 1 号", null, null)));
    }

    private static CustomerAddress address(long id, long ownerId, boolean isDefault, int revision) {
        return new CustomerAddress(id, ownerId, "张小橙", "13800138000", "深圳市南山区 1 号",
                isDefault, revision, NOW, NOW);
    }
}
