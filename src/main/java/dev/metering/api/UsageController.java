package dev.metering.api;

import dev.metering.ledger.ChargeResult;
import dev.metering.ledger.UsageReport;
import dev.metering.ledger.UsageService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** FR-03, for the Agent Runtime. */
@RestController
public class UsageController {

    private final UsageService usage;

    public UsageController(UsageService usage) {
        this.usage = usage;
    }

    /** 201 for a new event; 200 when the same event ID is reported again (a retry). */
    @PostMapping("/usage-events")
    ResponseEntity<ChargeResult> report(@RequestBody UsageReport report) {
        ChargeResult result = usage.report(report);
        return ResponseEntity.status(result.repeat() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }
}
