package app.product.session14.controller;

import app.product.session14.model.dto.CheckoutResponse;
import app.product.session14.service.ReservationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * ✅ ReservationController - REST API for reservation system
 * 
 * Endpoints:
 * 1. POST /api/checkout - Reserve stock (15 minutes)
 * 2. POST /api/orders/{orderId}/confirm-payment - Confirm payment
 * 3. DELETE /api/orders/{orderId} - Cancel order
 */
@RestController
@RequestMapping("/api")
@Slf4j
public class ReservationController {

    @Autowired
    private ReservationService reservationService;

    /**
     * ✅ Checkout & Reserve Stock
     * 
     * Request:
     * POST /api/checkout
     * {
     *   "productId": 1,
     *   "quantity": 2,
     *   "customerId": 100
     * }
     * 
     * Response (Success):
     * {
     *   "success": true,
     *   "message": "✅ Đặt hàng thành công! Vui lòng thanh toán trong 15 phút",
     *   "data": {
     *     "orderId": 123,
     *     "orderNumber": "ORDER-1234567890-ABC123DE",
     *     "expiresAt": 1234567890123
     *   },
     *   "code": "SUCCESS"
     * }
     * 
     * Response (Error):
     * {
     *   "success": false,
     *   "message": "❌ Sản phẩm đã hết hàng",
     *   "data": null,
     *   "code": "SOLD_OUT"
     * }
     */
    @PostMapping("/checkout")
    public ResponseEntity<CheckoutResponse> checkout(
            @RequestParam Long productId,
            @RequestParam Integer quantity,
            @RequestParam Long customerId) {

        log.info("📥 Checkout request: productId={}, qty={}, customer={}",
                productId, quantity, customerId);

        CheckoutResponse response = reservationService.checkout(productId, quantity, customerId);

        HttpStatus status = response.isSuccess() ? HttpStatus.OK : HttpStatus.BAD_REQUEST;
        return new ResponseEntity<>(response, status);
    }

    /**
     * ✅ Confirm Payment Success
     * 
     * Called by payment gateway after successful transaction
     * 
     * Request:
     * POST /api/orders/123/confirm-payment
     * 
     * Response:
     * {
     *   "success": true,
     *   "message": "...",
     *   "code": "SUCCESS"
     * }
     */
    @PostMapping("/orders/{orderId}/confirm-payment")
    public ResponseEntity<CheckoutResponse> confirmPayment(@PathVariable Long orderId) {
        log.info("💳 Payment confirmation request: orderId={}", orderId);

        CheckoutResponse response = reservationService.confirmPayment(orderId);

        HttpStatus status = response.isSuccess() ? HttpStatus.OK : HttpStatus.BAD_REQUEST;
        return new ResponseEntity<>(response, status);
    }

    /**
     * ✅ Cancel Order (User-initiated)
     * 
     * Request:
     * DELETE /api/orders/123
     * 
     * Response:
     * {
     *   "success": true,
     *   "message": "✅ Đã hủy đơn hàng",
     *   "code": "SUCCESS"
     * }
     */
    @DeleteMapping("/orders/{orderId}")
    public ResponseEntity<CheckoutResponse> cancelOrder(@PathVariable Long orderId) {
        log.info("❌ Cancel order request: orderId={}", orderId);

        CheckoutResponse response = reservationService.cancelOrder(orderId);

        HttpStatus status = response.isSuccess() ? HttpStatus.OK : HttpStatus.BAD_REQUEST;
        return new ResponseEntity<>(response, status);
    }

    /**
     * ✅ Health check endpoint
     */
    @GetMapping("/health")
    public ResponseEntity<String> health() {
        return ResponseEntity.ok("✅ API is running");
    }
}
