package vn.shop.perfume.chaos;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** API điều khiển sự cố giả lập: chỉ ADMIN và chỉ từ máy chạy backend (localhost, hoặc Next.js trên cùng máy). */
@RestController
@RequestMapping("/api/v1/admin/chaos")
@PreAuthorize("hasRole('ADMIN')")
@Profile("chaos")
class ChaosController {
    private final ChaosService chaos;

    ChaosController(ChaosService chaos) { this.chaos = chaos; }

    @ModelAttribute
    void localhostOnly(HttpServletRequest req) throws Exception {
        if (!InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chaos chỉ điều khiển được từ localhost");
        }
    }

    record LatencyBody(List<String> patterns, int minMs, int maxMs) {}
    record ErrorBody(List<String> patterns, int percent, int status) {}
    record PaymentBody(int failurePercent, int timeoutPercent, int timeoutMs, int calls, int intervalMs) {}

    @GetMapping("/status")
    ChaosService.Status status() { return chaos.status(); }

    @PutMapping("/latency")
    ChaosService.Status latency(@RequestBody LatencyBody b) {
        chaos.setLatency(new ChaosService.LatencyRule(b.patterns(), b.minMs(), b.maxMs()));
        return chaos.status();
    }

    @DeleteMapping("/latency")
    ChaosService.Status latencyOff() { chaos.setLatency(null); return chaos.status(); }

    @PutMapping("/error")
    ChaosService.Status error(@RequestBody ErrorBody b) {
        chaos.setError(new ChaosService.ErrorRule(b.patterns(), b.percent(), b.status()));
        return chaos.status();
    }

    @DeleteMapping("/error")
    ChaosService.Status errorOff() { chaos.setError(null); return chaos.status(); }

    @PostMapping("/memory/leak")
    ChaosService.Status leak(@RequestParam(defaultValue = "100") int mb) { chaos.leak(mb); return chaos.status(); }

    @DeleteMapping("/memory/leak")
    ChaosService.Status release() { chaos.releaseLeak(); System.gc(); return chaos.status(); }

    @PostMapping("/memory/gc-pressure")
    ChaosService.Status gc(@RequestParam(defaultValue = "60") int seconds) { chaos.gcPressure(seconds); return chaos.status(); }

    @PostMapping("/threads")
    ChaosService.Status threads(@RequestParam(defaultValue = "200") int count, @RequestParam(defaultValue = "60") int seconds) {
        chaos.spawnThreads(count, seconds);
        return chaos.status();
    }

    @PostMapping("/db/hold")
    ChaosService.Status db(@RequestParam(defaultValue = "10") int connections, @RequestParam(defaultValue = "30") int seconds) {
        chaos.holdDbConnections(connections, seconds);
        return chaos.status();
    }

    @PostMapping("/payment")
    ChaosService.Status payment(@RequestBody PaymentBody b) {
        chaos.setPayment(new ChaosService.PaymentSettings(b.failurePercent(), b.timeoutPercent(), b.timeoutMs()));
        if (b.calls() > 0) chaos.paymentBurst(b.calls(), b.intervalMs());
        return chaos.status();
    }

    @PostMapping("/reset")
    ChaosService.Status reset() { chaos.reset(); System.gc(); return chaos.status(); }
}
