package com.carservice.auth;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.CustomerRepository;
import com.carservice.erasure.CustomerErasingService;
import com.carservice.tenancy.SignedInUser;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Asks for the password before a customer is erased. That is slow, so it happens before the transaction. */
@Service
class CustomerErasureService {

    private static final String PASSWORD = "currentPassword";

    private final CustomerRepository customers;
    private final CurrentPassword currentPassword;
    private final CustomerErasingService erasing;

    CustomerErasureService(
            CustomerRepository customers, CurrentPassword currentPassword, CustomerErasingService erasing) {
        this.customers = customers;
        this.currentPassword = currentPassword;
        this.erasing = erasing;
    }

    void erase(SignedInUser me, UUID id, EraseCustomerRequest request) {
        // First, so that whoever repeats a request after a lost answer learns that it worked, and no attempt is
        // counted.
        customers.findById(id).orElseThrow(() -> new ApiException(ErrorCode.CUSTOMER_NOT_FOUND));
        String provenHash = currentPassword.prove(me.userId(), request.currentPassword(), PASSWORD);
        if (!erasing.erase(me, provenHash, id)) {
            throw CurrentPassword.wrong(PASSWORD);
        }
    }
}
