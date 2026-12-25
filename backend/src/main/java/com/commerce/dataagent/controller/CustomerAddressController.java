package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.customer.AddressRequest;
import com.commerce.dataagent.domain.vo.customer.CustomerAddressVO;
import com.commerce.dataagent.service.customer.CustomerAddressService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 顾客本人地址簿，归属由服务端会话决定，不接受请求中的 owner。 */
@RestController
@RequestMapping("/api/customer/addresses")
public class CustomerAddressController {

    private final CustomerAddressService addresses;

    CustomerAddressController(CustomerAddressService addresses) {
        this.addresses = addresses;
    }

    @GetMapping
    List<CustomerAddressVO> list(Authentication authentication) {
        return addresses.list(authentication.getName());
    }

    @PostMapping
    ResponseEntity<CustomerAddressVO> create(@RequestBody(required = false) AddressRequest request,
                                             Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(addresses.create(authentication.getName(), request));
    }

    @PutMapping("/{id}")
    CustomerAddressVO update(@PathVariable long id, @RequestBody(required = false) AddressRequest request,
                             Authentication authentication) {
        return addresses.update(authentication.getName(), id, request);
    }

    @PutMapping("/{id}/default")
    CustomerAddressVO setDefault(@PathVariable long id, Authentication authentication) {
        return addresses.setDefault(authentication.getName(), id);
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable long id, @RequestParam int revision,
                                Authentication authentication) {
        addresses.delete(authentication.getName(), id, revision);
        return ResponseEntity.noContent().build();
    }
}
