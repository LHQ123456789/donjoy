package dev.donjoy.controller;

import dev.donjoy.dto.BookingViews.RefundRequest;
import dev.donjoy.dto.BookingViews.Submit;
import dev.donjoy.dto.Result;
import dev.donjoy.service.BookingService;
import dev.donjoy.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
@Profile({"local","booking-test"})
public class BookingController {
    private final BookingService service;

    private long currentUser() {
        return UserHolder.getUser().getId();
    }

    @PostMapping
    public Result submit(@RequestBody Submit request) {
        return Result.ok(service.create(currentUser(),request));
    }

    @GetMapping
    public Result mine(@RequestParam(defaultValue="1") int page,
                       @RequestParam(defaultValue="10") int size) {
        return service.mine(currentUser(),page,size);
    }

    @GetMapping("/by-request/{requestId}")
    public Result byRequest(@PathVariable String requestId) {
        return Result.ok(service.find(currentUser(),requestId));
    }

    @GetMapping("/{id}")
    public Result detail(@PathVariable long id) {
        return Result.ok(service.detail(currentUser(),id));
    }

    @PostMapping("/{id}/mock-pay")
    public Result pay(@PathVariable long id) {
        return Result.ok(service.pay(currentUser(),id));
    }

    @PostMapping("/{id}/cancel")
    public Result cancel(@PathVariable long id) {
        return Result.ok(service.cancel(currentUser(),id));
    }

    @PostMapping("/{id}/refunds")
    public Result refund(@PathVariable long id,@RequestBody RefundRequest request) {
        return Result.ok(service.refund(currentUser(),id,request));
    }

    @GetMapping("/{id}/refunds/{refundId}")
    public Result refundDetail(@PathVariable long id,@PathVariable long refundId) {
        return Result.ok(service.refundDetail(currentUser(),id,refundId));
    }
}
