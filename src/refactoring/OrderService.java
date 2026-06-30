package refactoring;

import java.math.BigDecimal;

/**
 * OrderService đã được tái cấu trúc theo hướng Open/Closed Principle.
 *
 * Class này chỉ giữ vai trò điều phối luồng checkout:
 * 1. Kiểm tra trạng thái user.
 * 2. Tính tổng tiền giỏ hàng.
 * 3. Áp dụng voucher thông qua VoucherService.
 * 4. Thanh toán thông qua PaymentGatewayRegistry.
 * 5. Gửi thông báo thông qua NotificationService.
 *
 * Khi thêm voucher mới, payment method mới hoặc hình thức thông báo mới,
 * không cần sửa class này.
 */
public class OrderService {

    private final CartTotalCalculator cartTotalCalculator;
    private final VoucherService voucherService;
    private final PaymentGatewayRegistry paymentGatewayRegistry;
    private final NotificationService notificationService;

    public OrderService(
            CartTotalCalculator cartTotalCalculator,
            VoucherService voucherService,
            PaymentGatewayRegistry paymentGatewayRegistry,
            NotificationService notificationService
    ) {
        this.cartTotalCalculator = cartTotalCalculator;
        this.voucherService = voucherService;
        this.paymentGatewayRegistry = paymentGatewayRegistry;
        this.notificationService = notificationService;
    }

    public Order checkout(Cart cart, User user, String paymentMethod, String voucherCode) {
        validateUser(user);

        BigDecimal subtotal = cartTotalCalculator.calculate(cart);

        BigDecimal finalTotal = voucherService.applyVoucher(
                subtotal,
                new VoucherContext(cart, user, voucherCode)
        );

        PaymentGateway gateway = paymentGatewayRegistry.resolve(paymentMethod);

        PaymentResult paymentResult = gateway.pay(
                new PaymentRequest(user, finalTotal)
        );

        if (!paymentResult.success()) {
            throw new IllegalStateException("Payment failed: " + paymentResult.message());
        }

        Order order = new Order(user, finalTotal, "SUCCESS");

        notificationService.notifyOrderCreated(order);

        return order;
    }

    private void validateUser(User user) {
        if (user == null) {
            throw new IllegalArgumentException("User is required");
        }

        if (user.getStatus() != 1) {
            throw new IllegalStateException("User locked");
        }
    }
}
