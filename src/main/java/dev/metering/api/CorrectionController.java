package dev.metering.api;

import dev.metering.ledger.CorrectionResult;
import dev.metering.ledger.CorrectionService;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** FR-05, for the Operator. amount is the target: "correct to 40". */
@RestController
public class CorrectionController {

    record CorrectionRequest(String correctionId, BigDecimal amount, String reason) {
    }

    private final CorrectionService corrections;

    public CorrectionController(CorrectionService corrections) {
        this.corrections = corrections;
    }

    @PostMapping("/usage-events/{eventId}/corrections")
    ResponseEntity<CorrectionResult> correctCharge(@PathVariable String eventId,
            @RequestBody CorrectionRequest request) {
        CorrectionResult result = corrections.correctCharge(eventId, request.correctionId(), request.amount(),
                request.reason());
        return ResponseEntity.status(result.repeat() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    @PostMapping("/accounts/{accountId}/grants/{grantId}/corrections")
    ResponseEntity<CorrectionResult> correctGrant(@PathVariable String accountId, @PathVariable String grantId,
            @RequestBody CorrectionRequest request) {
        CorrectionResult result = corrections.correctGrant(accountId, grantId, request.correctionId(),
                request.amount(), request.reason());
        return ResponseEntity.status(result.repeat() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }
}
