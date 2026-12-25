package com.commerce.dataagent.service.customer;

import com.commerce.dataagent.domain.dto.customer.AddressRequest;
import com.commerce.dataagent.domain.entity.CustomerAddress;
import com.commerce.dataagent.domain.rule.customer.CustomerAddressRules;
import com.commerce.dataagent.domain.vo.customer.CustomerAddressVO;
import com.commerce.dataagent.exception.CustomerFailure;
import com.commerce.dataagent.mapper.AccountMapper;
import com.commerce.dataagent.mapper.CustomerAddressMapper;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 顾客本人地址簿。写操作先锁定顾客账号行串行化，
 * 再配合 (owner_id) WHERE is_default 的部分唯一索引保证至多一个默认地址。
 * 所有读写都带服务端 owner 条件，不接受请求中的归属。
 */
@Service
public class CustomerAddressService {

    private final AccountMapper accounts;
    private final CustomerAddressMapper addresses;

    CustomerAddressService(AccountMapper accounts, CustomerAddressMapper addresses) {
        this.accounts = accounts;
        this.addresses = addresses;
    }

    @Transactional(readOnly = true)
    public List<CustomerAddressVO> list(String username) {
        long ownerId = requireOwnerId(username);
        List<CustomerAddressVO> result = new ArrayList<>();
        for (CustomerAddress address : addresses.listOwned(ownerId)) {
            result.add(toView(address));
        }
        return List.copyOf(result);
    }

    /** 第一条地址自动成为默认地址；显式要求默认时先清除原默认再写入。 */
    @Transactional
    public CustomerAddressVO create(String username, AddressRequest request) {
        String recipient = CustomerAddressRules.requireRecipient(request == null ? null : request.recipient());
        String phone = CustomerAddressRules.requirePhone(request == null ? null : request.phone());
        String street = CustomerAddressRules.requireStreet(request == null ? null : request.street());
        long ownerId = lockOwnerId(username);
        int existing = addresses.countOwned(ownerId);
        if (existing >= CustomerAddressRules.MAX_ADDRESSES) {
            throw CustomerFailure.conflict("最多保存 " + CustomerAddressRules.MAX_ADDRESSES + " 条地址，请先删除不用的地址。");
        }
        boolean isDefault = existing == 0 || Boolean.TRUE.equals(request.isDefault());
        if (isDefault && existing > 0) {
            addresses.clearDefault(ownerId);
        }
        long id = addresses.insert(ownerId, recipient, phone, street, isDefault);
        return toView(requireOwned(id, ownerId));
    }

    /** 内容编辑要求提交读取到的修订号，不一致即拒绝，避免覆盖其他会话的修改。 */
    @Transactional
    public CustomerAddressVO update(String username, long id, AddressRequest request) {
        String recipient = CustomerAddressRules.requireRecipient(request == null ? null : request.recipient());
        String phone = CustomerAddressRules.requirePhone(request == null ? null : request.phone());
        String street = CustomerAddressRules.requireStreet(request == null ? null : request.street());
        int revision = requireRevision(request == null ? null : request.revision());
        long ownerId = lockOwnerId(username);
        requireOwned(id, ownerId);
        if (addresses.updateContent(id, ownerId, recipient, phone, street, revision) != 1) {
            throw CustomerFailure.conflict("地址已被其他操作修改，请刷新后重试。");
        }
        return toView(requireOwned(id, ownerId));
    }

    /** 删除默认地址后按创建时间与标识选取剩余第一条作为默认，无剩余则不保留默认。 */
    @Transactional
    public void delete(String username, long id, int revision) {
        long ownerId = lockOwnerId(username);
        CustomerAddress existing = requireOwned(id, ownerId);
        if (addresses.deleteOwned(id, ownerId, revision) != 1) {
            throw CustomerFailure.conflict("地址已被其他操作修改，请刷新后重试。");
        }
        if (existing.isDefault()) {
            List<CustomerAddress> remaining = addresses.listOwned(ownerId);
            if (!remaining.isEmpty()) {
                addresses.markDefault(remaining.get(0).id(), ownerId);
            }
        }
    }

    /** 设置默认只改变默认标记，不改变内容修订号，避免仅切换默认就使既有结算预览失效。 */
    @Transactional
    public CustomerAddressVO setDefault(String username, long id) {
        long ownerId = lockOwnerId(username);
        requireOwned(id, ownerId);
        addresses.clearDefault(ownerId);
        addresses.markDefault(id, ownerId);
        return toView(requireOwned(id, ownerId));
    }

    private long requireOwnerId(String username) {
        return accounts.findCustomerId(username)
                .orElseThrow(() -> CustomerFailure.missing("顾客账号不存在。"));
    }

    private long lockOwnerId(String username) {
        return accounts.lockCustomerId(username)
                .orElseThrow(() -> CustomerFailure.missing("顾客账号不存在。"));
    }

    private CustomerAddress requireOwned(long id, long ownerId) {
        CustomerAddress address = addresses.findOwned(id, ownerId);
        if (address == null) {
            throw CustomerFailure.missing("地址不存在。");
        }
        return address;
    }

    private static int requireRevision(Integer revision) {
        if (revision == null || revision < 1) {
            throw CustomerFailure.invalid("请提交地址的当前修订号。");
        }
        return revision;
    }

    private static CustomerAddressVO toView(CustomerAddress address) {
        return new CustomerAddressVO(address.id(), address.recipient(), address.phone(), address.street(),
                address.isDefault(), address.revision(), address.createdAt(), address.updatedAt());
    }
}
