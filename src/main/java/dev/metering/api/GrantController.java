package dev.metering.api;

import dev.metering.ledger.GrantResult;
import dev.metering.ledger.GrantService;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** FR-01, for the Operator. */
@RestController
public class GrantController {

    record GrantRequest(String grantId, BigDecimal amount) {
    }

    private final GrantService grants;

    public GrantController(GrantService grants) {
        this.grants = grants;
    }

    /** 201 for a new grant; 200 when the same grant ID is sent again (a repeat). */
    @PostMapping("/accounts/{accountId}/grants")
    ResponseEntity<GrantResult> grant(@PathVariable String accountId, @RequestBody GrantRequest request) {
        GrantResult result = grants.grant(accountId, request.grantId(), request.amount());
        return ResponseEntity.status(result.repeat() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }
}
