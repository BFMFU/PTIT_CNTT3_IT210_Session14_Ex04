package app.product.session14.exception;

/**
 * ✅ Custom Exceptions for Inventory System
 */

public class ProductNotFoundException extends RuntimeException {
    public ProductNotFoundException(String msg) {
        super(msg);
    }
}

public class InsufficientStockException extends RuntimeException {
    public InsufficientStockException(String msg) {
        super(msg);
    }
}

public class InsufficientBalanceException extends RuntimeException {
    public InsufficientBalanceException(String msg) {
        super(msg);
    }
}

public class OrderNotFoundException extends RuntimeException {
    public OrderNotFoundException(String msg) {
        super(msg);
    }
}

public class OrderExpiredException extends RuntimeException {
    public OrderExpiredException(String msg) {
        super(msg);
    }
}

public class ReservationLockException extends RuntimeException {
    public ReservationLockException(String msg) {
        super(msg);
    }

    public ReservationLockException(String msg, Throwable cause) {
        super(msg, cause);
    }
}
