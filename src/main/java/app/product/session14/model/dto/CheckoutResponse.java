package app.product.session14.model.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * ✅ DTO for Checkout Response
 */
@Data
@AllArgsConstructor
public class CheckoutResponse {
    private boolean success;
    private String message;
    private CheckoutData data;
    private String code;

    /**
     * Success response
     */
    public static CheckoutResponse success(Long orderId, String orderNumber, Long expiresAt) {
        return new CheckoutResponse(
            true,
            "✅ Đặt hàng thành công! Vui lòng thanh toán trong 15 phút",
            new CheckoutData(orderId, orderNumber, expiresAt),
            "SUCCESS"
        );
    }

    /**
     * Product not found
     */
    public static CheckoutResponse productNotFound() {
        return new CheckoutResponse(
            false,
            "❌ Sản phẩm không tồn tại",
            null,
            "PRODUCT_NOT_FOUND"
        );
    }

    /**
     * Sold out
     */
    public static CheckoutResponse soldOut(String productName) {
        return new CheckoutResponse(
            false,
            "❌ " + productName + " đã hết hàng",
            null,
            "SOLD_OUT"
        );
    }

    /**
     * Insufficient balance
     */
    public static CheckoutResponse insufficientBalance() {
        return new CheckoutResponse(
            false,
            "❌ Số dư ví không đủ",
            null,
            "INSUFFICIENT_BALANCE"
        );
    }

    /**
     * System busy (after retries)
     */
    public static CheckoutResponse systemBusy() {
        return new CheckoutResponse(
            false,
            "⚠️ Hệ thống bận vì lưu lượng cao. Vui lòng thử lại sau",
            null,
            "SYSTEM_BUSY"
        );
    }

    /**
     * Generic error
     */
    public static CheckoutResponse error(String msg) {
        return new CheckoutResponse(
            false,
            "❌ Lỗi: " + msg,
            null,
            "ERROR"
        );
    }

    /**
     * Invalid input
     */
    public static CheckoutResponse invalidInput(String msg) {
        return new CheckoutResponse(
            false,
            "❌ Dữ liệu không hợp lệ: " + msg,
            null,
            "INVALID_INPUT"
        );
    }
}

@Data
@AllArgsConstructor
class CheckoutData {
    private Long orderId;
    private String orderNumber;
    private Long expiresAt;  // Milliseconds timestamp when reservation expires
}
