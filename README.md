# README.md

# NguyenThanhTung_Hackathon_AI_DE_001

## 1. Mục tiêu kỹ thuật chung

Bài làm sử dụng AI để hỗ trợ tái cấu trúc, phân tích lỗi bảo mật và thiết kế hệ thống cho dự án Java/Spring Boot.

Các mục tiêu chính:

1. Tách logic thanh toán, voucher và thông báo ra khỏi `OrderService.checkout`.
2. Đảm bảo hệ thống tuân thủ **Open/Closed Principle**: thêm voucher, thêm payment method hoặc đổi kênh thông báo mà không sửa hàm checkout cốt lõi.
3. Sửa lỗi JWT hết hạn gây HTTP 500, chuyển về HTTP 401 với JSON thống nhất.
4. Thiết kế hệ thống Rikkei Logistics gồm tech stack, entities và ERD.

---

# PHẦN 1: TÁI CẤU TRÚC HỆ THỐNG ĐỂ DỄ MỞ RỘNG

## 1.1. Mục tiêu kỹ thuật

Đoạn code ban đầu vi phạm nghiêm trọng **Open/Closed Principle** vì toàn bộ logic được viết trực tiếp trong một hàm:

* Tính tổng tiền.
* Xử lý voucher.
* Chọn cổng thanh toán.
* Gửi email thông báo.

Khi thêm voucher mới như `NEWUSER`, `BLACKFRIDAY`, hoặc thêm payment như `ZALOPAY`, `APPLEPAY`, lập trình viên phải sửa trực tiếp vào `checkout`, làm tăng rủi ro hỏng logic cũ.

Giải pháp được chọn:

| Thành phần          | Giải pháp                                                               |
| ------------------- | ----------------------------------------------------------------------- |
| Tính tổng giỏ hàng  | `CartTotalCalculator`                                                   |
| Xử lý voucher       | Strategy Pattern: `VoucherPolicy`                                       |
| Cổng thanh toán     | Strategy/Registry: `PaymentGateway` + `PaymentGatewayRegistry`          |
| Thông báo           | Strategy Pattern: `NotificationSender`                                  |
| Điều phối nghiệp vụ | `OrderService` chỉ gọi các service, không chứa if-else nghiệp vụ cụ thể |

---

## 1.2. Prompt Chain đã sử dụng

### Prompt 1

```text
Hãy phân tích đoạn code OrderService.checkout dưới đây và chỉ ra các vi phạm nguyên tắc thiết kế phần mềm, đặc biệt là Open/Closed Principle, Single Responsibility Principle và Dependency Inversion Principle.
```

### Prompt 2

```text
Hãy đề xuất kiến trúc refactor cho OrderService sao cho khi thêm voucher mới hoặc payment method mới thì không cần sửa hàm checkout. Ưu tiên dùng Strategy Pattern, interface và registry.
```

### Prompt 3

```text
Hãy sinh code Java cho kiến trúc đã đề xuất. Tách riêng các thành phần: CartTotalCalculator, VoucherPolicy, VoucherService, PaymentGateway, PaymentGatewayRegistry, NotificationSender và OrderService.
```

### Prompt 4

```text
Hãy review lại code vừa sinh. Kiểm tra xem còn if-else xử lý voucher/payment trong OrderService không, có dùng double cho tiền không, có nguy cơ total âm không, và đề xuất bản sửa tốt hơn.
```

### Prompt 5

```text
Hãy chỉnh lại code để dùng BigDecimal thay vì double, đảm bảo voucher FREESHIP không làm tổng tiền âm, và payment method không hard-code trong hàm checkout.
```

---

## 1.3. Phân tích lỗi AI ở lần sinh code đầu tiên

Ở lần sinh code đầu tiên, AI vẫn tạo một `VoucherFactory` có dạng:

```java
if (voucherCode.startsWith("VIP")) return new VipVoucher();
else if (voucherCode.startsWith("FREESHIP")) return new FreeshipVoucher();
```

Điểm chưa tối ưu:

1. Logic voucher vẫn bị hard-code trong factory.
2. Khi thêm voucher mới vẫn phải sửa factory.
3. AI dùng `double` để tính tiền, dễ sai số khi xử lý tiền tệ.
4. Voucher `FREESHIP` trừ 30.000 VNĐ có thể làm tổng tiền bị âm.

Cách khắc phục:

* Đổi sang danh sách `List<VoucherPolicy>` được inject.
* Mỗi voucher tự quyết định có hỗ trợ mã hay không qua hàm `supports`.
* Dùng `BigDecimal` thay cho `double`.
* Dùng `max(BigDecimal.ZERO)` để không cho tổng tiền âm.

---

## 1.4. Code giải pháp Phần 1

### `src/refactoring/VoucherPolicy.java`

```java
package refactoring;

import java.math.BigDecimal;

public interface VoucherPolicy {
    boolean supports(String voucherCode);

    BigDecimal apply(BigDecimal currentTotal, VoucherContext context);
}
```

### `src/refactoring/VoucherContext.java`

```java
package refactoring;

public record VoucherContext(
        Cart cart,
        User user,
        String voucherCode
) {
}
```

### `src/refactoring/VipVoucherPolicy.java`

```java
package refactoring;

import java.math.BigDecimal;

public class VipVoucherPolicy implements VoucherPolicy {

    @Override
    public boolean supports(String voucherCode) {
        return voucherCode != null && voucherCode.startsWith("VIP");
    }

    @Override
    public BigDecimal apply(BigDecimal currentTotal, VoucherContext context) {
        return currentTotal.multiply(new BigDecimal("0.8"));
    }
}
```

### `src/refactoring/FreeshipVoucherPolicy.java`

```java
package refactoring;

import java.math.BigDecimal;

public class FreeshipVoucherPolicy implements VoucherPolicy {

    private static final BigDecimal DISCOUNT_AMOUNT = new BigDecimal("30000");

    @Override
    public boolean supports(String voucherCode) {
        return voucherCode != null && voucherCode.startsWith("FREESHIP");
    }

    @Override
    public BigDecimal apply(BigDecimal currentTotal, VoucherContext context) {
        return currentTotal.subtract(DISCOUNT_AMOUNT).max(BigDecimal.ZERO);
    }
}
```

### `src/refactoring/VoucherService.java`

```java
package refactoring;

import java.math.BigDecimal;
import java.util.List;

public class VoucherService {

    private final List<VoucherPolicy> policies;

    public VoucherService(List<VoucherPolicy> policies) {
        this.policies = policies;
    }

    public BigDecimal applyVoucher(BigDecimal subtotal, VoucherContext context) {
        String voucherCode = context.voucherCode();

        if (voucherCode == null || voucherCode.isBlank()) {
            return subtotal;
        }

        return policies.stream()
                .filter(policy -> policy.supports(voucherCode))
                .findFirst()
                .map(policy -> policy.apply(subtotal, context))
                .orElse(subtotal);
    }
}
```

### `src/refactoring/PaymentGateway.java`

```java
package refactoring;

public interface PaymentGateway {
    String method();

    PaymentResult pay(PaymentRequest request);
}
```

### `src/refactoring/PaymentRequest.java`

```java
package refactoring;

import java.math.BigDecimal;

public record PaymentRequest(
        User user,
        BigDecimal amount
) {
}
```

### `src/refactoring/PaymentResult.java`

```java
package refactoring;

public record PaymentResult(
        boolean success,
        String transactionId,
        String message
) {
}
```

### `src/refactoring/MomoPaymentGateway.java`

```java
package refactoring;

public class MomoPaymentGateway implements PaymentGateway {

    @Override
    public String method() {
        return "MOMO";
    }

    @Override
    public PaymentResult pay(PaymentRequest request) {
        System.out.println("Connecting to Momo API...");
        return new PaymentResult(true, "MOMO_TXN_001", "Payment success");
    }
}
```

### `src/refactoring/VnPayPaymentGateway.java`

```java
package refactoring;

public class VnPayPaymentGateway implements PaymentGateway {

    @Override
    public String method() {
        return "VNPAY";
    }

    @Override
    public PaymentResult pay(PaymentRequest request) {
        System.out.println("Connecting to VNPay API...");
        return new PaymentResult(true, "VNPAY_TXN_001", "Payment success");
    }
}
```

### `src/refactoring/PaymentGatewayRegistry.java`

```java
package refactoring;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public class PaymentGatewayRegistry {

    private final Map<String, PaymentGateway> gateways;

    public PaymentGatewayRegistry(List<PaymentGateway> gatewayList) {
        this.gateways = gatewayList.stream()
                .collect(Collectors.toUnmodifiableMap(
                        gateway -> gateway.method().toUpperCase(),
                        Function.identity()
                ));
    }

    public PaymentGateway resolve(String paymentMethod) {
        if (paymentMethod == null || paymentMethod.isBlank()) {
            throw new IllegalArgumentException("Payment method is required");
        }

        PaymentGateway gateway = gateways.get(paymentMethod.toUpperCase());

        if (gateway == null) {
            throw new UnsupportedOperationException("Payment not supported: " + paymentMethod);
        }

        return gateway;
    }
}
```

### `src/refactoring/NotificationSender.java`

```java
package refactoring;

public interface NotificationSender {
    void send(Order order);
}
```

### `src/refactoring/EmailNotificationSender.java`

```java
package refactoring;

public class EmailNotificationSender implements NotificationSender {

    @Override
    public void send(Order order) {
        System.out.println("Sending email to "
                + order.getUser().getEmail()
                + " about order details...");
    }
}
```

### `src/refactoring/SmsNotificationSender.java`

```java
package refactoring;

public class SmsNotificationSender implements NotificationSender {

    @Override
    public void send(Order order) {
        System.out.println("Sending SMS to "
                + order.getUser().getPhone()
                + " about order details...");
    }
}
```

### `src/refactoring/NotificationService.java`

```java
package refactoring;

import java.util.List;

public class NotificationService {

    private final List<NotificationSender> senders;

    public NotificationService(List<NotificationSender> senders) {
        this.senders = senders;
    }

    public void notifyOrderCreated(Order order) {
        senders.forEach(sender -> sender.send(order));
    }
}
```

### `src/refactoring/CartTotalCalculator.java`

```java
package refactoring;

import java.math.BigDecimal;

public class CartTotalCalculator {

    public BigDecimal calculate(Cart cart) {
        if (cart == null || cart.getItems() == null || cart.getItems().isEmpty()) {
            return BigDecimal.ZERO;
        }

        return cart.getItems().stream()
                .map(item -> item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
```

### `src/refactoring/OrderService.java`

```java
package refactoring;

import java.math.BigDecimal;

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
        PaymentResult paymentResult = gateway.pay(new PaymentRequest(user, finalTotal));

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
```

---

## 1.5. Vì sao giải pháp này dễ mở rộng?

### Thêm voucher mới

Chỉ cần thêm class:

```java
public class NewUserVoucherPolicy implements VoucherPolicy {
    @Override
    public boolean supports(String voucherCode) {
        return voucherCode != null && voucherCode.startsWith("NEWUSER");
    }

    @Override
    public BigDecimal apply(BigDecimal currentTotal, VoucherContext context) {
        return currentTotal.subtract(new BigDecimal("50000")).max(BigDecimal.ZERO);
    }
}
```

Không sửa `OrderService`.

### Thêm payment mới

Chỉ cần thêm class:

```java
public class ZaloPayPaymentGateway implements PaymentGateway {
    @Override
    public String method() {
        return "ZALOPAY";
    }

    @Override
    public PaymentResult pay(PaymentRequest request) {
        System.out.println("Connecting to ZaloPay API...");
        return new PaymentResult(true, "ZALOPAY_TXN_001", "Payment success");
    }
}
```

Không sửa `OrderService`.

### Đổi Email sang SMS

Chỉ thay cấu hình hoặc danh sách `NotificationSender`, không sửa logic checkout.

---

# PHẦN 2: DEBUGGING BẢO MẬT VÀ XỬ LÝ LỖI HỆ THỐNG

## 2.1. Mục tiêu kỹ thuật

Lỗi hiện tại:

```text
io.jsonwebtoken.ExpiredJwtException: JWT expired...
```

Khi token hết hạn, hệ thống đang trả về:

```text
HTTP 500 Internal Server Error
```

Trong khi kết quả đúng phải là:

```json
{
  "error": "AUTH_FAILED",
  "message": "JWT expired"
}
```

Mục tiêu:

1. Không để lỗi JWT làm crash server.
2. Chuẩn hóa toàn bộ lỗi xác thực thành HTTP 401.
3. Trả JSON thống nhất.
4. Không hard-code secret key trong source code.
5. Không xử lý response rải rác bằng try-catch thủ công ở nhiều filter.

---

## 2.2. Prompt Chain đã sử dụng

### Prompt 1

```text
Hãy phân tích nguyên nhân vì sao ExpiredJwtException trong JwtAuthenticationFilter làm server trả về HTTP 500 thay vì HTTP 401.
```

### Prompt 2

```text
Trong Spring Security, lỗi xảy ra ở OncePerRequestFilter có được @ControllerAdvice bắt không? Nếu không thì nên xử lý tập trung ở đâu?
```

### Prompt 3

```text
Hãy đề xuất giải pháp xử lý lỗi xác thực JWT tập trung, trả về JSON format {"error": "AUTH_FAILED", "message": "..."} cho mọi lỗi token hết hạn, token sai chữ ký hoặc token không hợp lệ.
```

### Prompt 4

```text
Hãy sinh code Java Spring Boot gồm JwtAuthenticationEntryPoint, JwtAuthenticationFilter đã sửa, SecurityConfig, ApiError response. Giải thích vì sao không nên chỉ try-catch và response.getWriter() trực tiếp trong filter.
```

### Prompt 5

```text
Hãy review code bảo mật vừa sinh: kiểm tra hard-coded secret key, lỗi jjwt deprecated API, và đề xuất cách dùng secret key từ application.yml hoặc biến môi trường.
```

---

## 2.3. Nguyên nhân gốc rễ

Lỗi xảy ra tại dòng parse token:

```java
Jwts.parser()
    .setSigningKey(SECRET_KEY)
    .parseClaimsJws(token)
```

Khi token hết hạn, thư viện JJWT ném ra `ExpiredJwtException`.

Vấn đề là exception này xảy ra trong **Security Filter Layer**, trước khi request đi vào controller. Vì vậy, nếu không có cơ chế bắt lỗi ở tầng security, exception sẽ bị đẩy ra ngoài và server trả về HTTP 500.

`@ControllerAdvice` thường xử lý exception trong controller/service layer, không phải giải pháp ổn định để bắt lỗi phát sinh trực tiếp trong security filter.

---

## 2.4. Vì sao không nên chỉ try-catch đơn thuần trong Filter?

Có thể viết:

```java
try {
    // parse JWT
} catch (ExpiredJwtException e) {
    response.setStatus(401);
    response.getWriter().write(...);
}
```

Nhưng cách này chưa tối ưu vì:

1. Format lỗi bị viết cứng trong filter.
2. Nếu có filter khác cũng phát sinh lỗi xác thực, phải lặp lại code.
3. Khó kiểm soát logging, status code, content type một cách đồng nhất.
4. Filter bị phình to, vừa parse token vừa chịu trách nhiệm render lỗi.
5. Không tận dụng đúng cơ chế xử lý lỗi xác thực của Spring Security.

Giải pháp tốt hơn là filter chỉ phát hiện lỗi và chuyển quyền xử lý về một điểm tập trung: `AuthenticationEntryPoint`.

---

## 2.5. Code giải pháp Phần 2

### `src/security/ApiError.java`

```java
package security;

import java.time.Instant;

public record ApiError(
        String error,
        String message,
        String path,
        Instant timestamp
) {
}
```

### `src/security/JwtAuthenticationEntryPoint.java`

```java
package security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.io.IOException;
import java.time.Instant;

public class JwtAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    public JwtAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException
    ) throws IOException {

        ApiError error = new ApiError(
                "AUTH_FAILED",
                authException.getMessage(),
                request.getRequestURI(),
                Instant.now()
        );

        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");

        objectMapper.writeValue(response.getOutputStream(), error);
    }
}
```

### `src/security/JwtService.java`

Ví dụ với JJWT 0.12.x:

```java
package security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;

public class JwtService {

    private final String secret;

    public JwtService(String secret) {
        this.secret = secret;
    }

    public String extractUsername(String token) {
        return extractAllClaims(token).getSubject();
    }

    public Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private SecretKey getSigningKey() {
        byte[] keyBytes = Decoders.BASE64.decode(secret);
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
```

### `src/security/JwtAuthenticationFilter.java`

```java
package security;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserDetailsService userDetailsService;
    private final JwtAuthenticationEntryPoint authenticationEntryPoint;

    public JwtAuthenticationFilter(
            JwtService jwtService,
            UserDetailsService userDetailsService,
            JwtAuthenticationEntryPoint authenticationEntryPoint
    ) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(7);

        try {
            String username = jwtService.extractUsername(token);

            if (username != null
                    && SecurityContextHolder.getContext().getAuthentication() == null) {

                UserDetails userDetails = userDetailsService.loadUserByUsername(username);

                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(
                                userDetails,
                                null,
                                userDetails.getAuthorities()
                        );

                authentication.setDetails(
                        new WebAuthenticationDetailsSource().buildDetails(request)
                );

                SecurityContextHolder.getContext().setAuthentication(authentication);
            }

            filterChain.doFilter(request, response);

        } catch (ExpiredJwtException ex) {
            SecurityContextHolder.clearContext();

            authenticationEntryPoint.commence(
                    request,
                    response,
                    new BadCredentialsException("JWT expired", ex)
            );

        } catch (JwtException | IllegalArgumentException ex) {
            SecurityContextHolder.clearContext();

            authenticationEntryPoint.commence(
                    request,
                    response,
                    new BadCredentialsException("Invalid JWT token", ex)
            );
        }
    }
}
```

### `src/security/SecurityConfig.java`

```java
package security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SecurityConfig {

    @Value("${security.jwt.secret}")
    private String jwtSecret;

    @Bean
    public JwtService jwtService() {
        return new JwtService(jwtSecret);
    }

    @Bean
    public JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint(ObjectMapper objectMapper) {
        return new JwtAuthenticationEntryPoint(objectMapper);
    }

    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter(
            JwtService jwtService,
            UserDetailsService userDetailsService,
            JwtAuthenticationEntryPoint authenticationEntryPoint
    ) {
        return new JwtAuthenticationFilter(
                jwtService,
                userDetailsService,
                authenticationEntryPoint
        );
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            JwtAuthenticationEntryPoint authenticationEntryPoint
    ) throws Exception {

        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .exceptionHandling(exception ->
                        exception.authenticationEntryPoint(authenticationEntryPoint)
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/auth/**").permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(
                        jwtAuthenticationFilter,
                        UsernamePasswordAuthenticationFilter.class
                )
                .build();
    }
}
```

### `application.yml`

```yaml
security:
  jwt:
    secret: ${JWT_SECRET}
```

Lưu ý: `JWT_SECRET` nên là chuỗi Base64 đủ mạnh, không commit trực tiếp vào Git.

---

## 2.6. Kết quả mong muốn

Khi token hết hạn:

```json
{
  "error": "AUTH_FAILED",
  "message": "JWT expired",
  "path": "/api/v1/orders",
  "timestamp": "2026-06-30T..."
}
```

HTTP status:

```text
401 Unauthorized
```

Khi token sai chữ ký hoặc sai định dạng:

```json
{
  "error": "AUTH_FAILED",
  "message": "Invalid JWT token",
  "path": "/api/v1/orders",
  "timestamp": "2026-06-30T..."
}
```

HTTP status:

```text
401 Unauthorized
```

---

# PHẦN 3: PHÂN TÍCH VÀ THIẾT KẾ HỆ THỐNG VỚI AI

# Nhiệm vụ 1: Đề xuất giải pháp công nghệ

## 3.1. Prompt yêu cầu AI đề xuất Tech Stack

```text
Bạn là Solution Architect. Hãy đề xuất Tech Stack cho dự án Rikkei Logistics.

Bối cảnh:
- Startup giao hàng siêu tốc.
- Có Mobile App cho khách hàng và tài xế.
- Có Web Admin cho nhân viên điều phối.
- Có 3 role chính: Khách hàng, Tài xế, Quản trị viên.
- Khách hàng có loại Thường và VIP.
- Có nghiệp vụ tính phí giao hàng phức tạp.
- Có mã giảm giá với điều kiện không áp dụng cho hàng > 30kg.
- Cần tracking trạng thái đơn hàng real-time trên app.

Yêu cầu:
1. Đề xuất frontend mobile, web admin, backend, database, cache, realtime, message queue, cloud/deployment.
2. Giải thích lý do chọn từng công nghệ theo góc nhìn thuyết phục khách hàng.
3. Nêu rủi ro kỹ thuật và cách giảm thiểu.
4. Đề xuất kiến trúc phù hợp cho startup giai đoạn đầu, tránh over-engineering.
```

## 3.2. Tóm tắt Tech Stack đề xuất

| Thành phần             | Công nghệ đề xuất                    | Lý do                                                               |
| ---------------------- | ------------------------------------ | ------------------------------------------------------------------- |
| Mobile App             | Flutter                              | Một codebase cho iOS/Android, phù hợp startup cần ra sản phẩm nhanh |
| Web Admin              | ReactJS hoặc Next.js                 | Dễ xây dashboard điều phối, hệ sinh thái mạnh                       |
| Backend                | Spring Boot 3 + Java 21              | Phù hợp nghiệp vụ phức tạp, bảo mật tốt, dễ mở rộng                 |
| Database               | PostgreSQL                           | Dữ liệu quan hệ rõ ràng, transaction tốt                            |
| Cache/Realtime Support | Redis                                | Lưu trạng thái tài xế online, cache vị trí gần nhất                 |
| Realtime Tracking      | WebSocket/STOMP                      | Đẩy trạng thái đơn hàng theo thời gian thực                         |
| Notification           | Firebase Cloud Messaging             | Push notification cho mobile app                                    |
| Message Queue          | RabbitMQ                             | Xử lý bất đồng bộ: notification, tracking event, payment callback   |
| Map Service            | Google Maps API hoặc Mapbox          | Tính khoảng cách, định vị, tracking                                 |
| Deployment             | Docker + CI/CD                       | Dễ đóng gói, dễ triển khai                                          |
| Cloud                  | AWS/GCP/Azure hoặc VPS giai đoạn đầu | Linh hoạt theo ngân sách                                            |

## 3.3. Nhận xét phản biện

Tôi đồng ý với đề xuất dùng **Spring Boot + PostgreSQL + Redis + WebSocket** vì nghiệp vụ logistics có nhiều logic trạng thái, tính phí và tracking realtime.

Tuy nhiên, tôi không đề xuất triển khai microservices ngay từ đầu. Với startup giai đoạn đầu, microservices làm tăng chi phí vận hành, logging, deployment và monitoring. Kiến trúc phù hợp hơn là **Modular Monolith**:

* Module User.
* Module Order.
* Module Pricing.
* Module Voucher.
* Module Tracking.
* Module Notification.
* Module Payment.

Khi hệ thống lớn hơn, có thể tách dần module tracking hoặc notification thành service riêng.

---

# Nhiệm vụ 2: Phân tích thực thể

## 3.4. Prompt yêu cầu AI phân tích Entity

```text
Bạn là System Analyst. Hãy phân tích nghiệp vụ Rikkei Logistics và đề xuất các thực thể database cốt lõi.

Nghiệp vụ:
- Có User với role CUSTOMER, DRIVER, ADMIN.
- Customer có loại NORMAL hoặc VIP.
- Driver có thông tin phương tiện, trạng thái sẵn sàng và vị trí hiện tại.
- Delivery Order có người gửi, người nhận, địa chỉ lấy hàng, địa chỉ giao hàng, quãng đường, trọng lượng, trạng thái, phí.
- Công thức tính phí gồm phí quãng đường, phụ phí trọng lượng, VIP privilege và voucher.
- Voucher FREESHIP50 giảm tối đa 50.000 VNĐ nhưng không áp dụng cho hàng > 30kg.
- Tracking trạng thái đơn hàng realtime.
- Có thanh toán và thông báo.

Yêu cầu:
1. Liệt kê entities cốt lõi.
2. Với mỗi entity, nêu các field quan trọng.
3. Nêu quan hệ giữa các entities.
4. Đề xuất thiết kế đủ tốt cho MVP nhưng vẫn mở rộng được.
```

## 3.5. Danh sách Entities

### 1. `users`

| Field         | Ý nghĩa                 |
| ------------- | ----------------------- |
| id            | Khóa chính              |
| name          | Họ tên                  |
| email         | Email đăng nhập         |
| phone         | Số điện thoại           |
| password_hash | Mật khẩu đã mã hóa      |
| role          | CUSTOMER, DRIVER, ADMIN |
| status        | ACTIVE, LOCKED          |
| created_at    | Ngày tạo                |

### 2. `customer_profiles`

| Field           | Ý nghĩa          |
| --------------- | ---------------- |
| id              | Khóa chính       |
| user_id         | FK tới users     |
| customer_type   | NORMAL, VIP      |
| default_address | Địa chỉ mặc định |

### 3. `driver_profiles`

| Field               | Ý nghĩa                  |
| ------------------- | ------------------------ |
| id                  | Khóa chính               |
| user_id             | FK tới users             |
| license_no          | Số GPLX                  |
| vehicle_type        | Loại phương tiện         |
| current_lat         | Vĩ độ hiện tại           |
| current_lng         | Kinh độ hiện tại         |
| availability_status | AVAILABLE, BUSY, OFFLINE |

### 4. `delivery_orders`

| Field             | Ý nghĩa                                                        |
| ----------------- | -------------------------------------------------------------- |
| id                | Khóa chính                                                     |
| order_code        | Mã đơn                                                         |
| customer_id       | FK tới customer_profiles                                       |
| driver_id         | FK tới driver_profiles, có thể null                            |
| pickup_address    | Địa chỉ lấy hàng                                               |
| dropoff_address   | Địa chỉ giao hàng                                              |
| distance_km       | Quãng đường                                                    |
| weight_kg         | Trọng lượng                                                    |
| is_bulky          | Hàng cồng kềnh                                                 |
| status            | CREATED, ASSIGNED, PICKED_UP, DELIVERING, COMPLETED, CANCELLED |
| base_distance_fee | Phí quãng đường gốc                                            |
| weight_surcharge  | Phụ phí trọng lượng                                            |
| discount_amount   | Số tiền giảm                                                   |
| total_fee         | Tổng tiền cuối                                                 |
| created_at        | Ngày tạo                                                       |

### 5. `pricing_rules`

| Field     | Ý nghĩa                |
| --------- | ---------------------- |
| id        | Khóa chính             |
| name      | Tên rule               |
| rule_type | DISTANCE, WEIGHT       |
| value     | Giá trị                |
| active    | Đang áp dụng hay không |

### 6. `vouchers`

| Field          | Ý nghĩa           |
| -------------- | ----------------- |
| id             | Khóa chính        |
| code           | Mã voucher        |
| discount_type  | FIXED, PERCENT    |
| max_discount   | Mức giảm tối đa   |
| condition_note | Điều kiện áp dụng |
| active         | Trạng thái        |
| expired_at     | Ngày hết hạn      |

### 7. `order_vouchers`

| Field           | Ý nghĩa                |
| --------------- | ---------------------- |
| order_id        | FK tới delivery_orders |
| voucher_id      | FK tới vouchers        |
| discount_amount | Số tiền đã giảm        |

### 8. `tracking_events`

| Field      | Ý nghĩa                           |
| ---------- | --------------------------------- |
| id         | Khóa chính                        |
| order_id   | FK tới delivery_orders            |
| status     | Trạng thái tại thời điểm cập nhật |
| lat        | Vĩ độ                             |
| lng        | Kinh độ                           |
| message    | Ghi chú                           |
| created_at | Thời gian cập nhật                |

### 9. `payments`

| Field           | Ý nghĩa                         |
| --------------- | ------------------------------- |
| id              | Khóa chính                      |
| order_id        | FK tới delivery_orders          |
| method          | CASH, MOMO, VNPAY               |
| amount          | Số tiền                         |
| status          | PENDING, PAID, FAILED, REFUNDED |
| transaction_ref | Mã giao dịch                    |
| paid_at         | Thời gian thanh toán            |

### 10. `notifications`

| Field      | Ý nghĩa                             |
| ---------- | ----------------------------------- |
| id         | Khóa chính                          |
| user_id    | FK tới users                        |
| order_id   | FK tới delivery_orders, có thể null |
| channel    | PUSH, EMAIL, SMS                    |
| title      | Tiêu đề                             |
| content    | Nội dung                            |
| status     | SENT, FAILED, PENDING               |
| created_at | Ngày tạo                            |

---

# Nhiệm vụ 3: Thiết kế ERD

## 3.6. Prompt yêu cầu AI tạo Mermaid ERD

```text
Dựa trên danh sách entities đã chốt cho Rikkei Logistics, hãy tạo mã Mermaid ERD.

Entities gồm:
- users
- customer_profiles
- driver_profiles
- delivery_orders
- pricing_rules
- vouchers
- order_vouchers
- tracking_events
- payments
- notifications

Yêu cầu:
1. Dùng cú pháp erDiagram của Mermaid.
2. Thể hiện rõ khóa chính PK và khóa ngoại FK.
3. Thể hiện quan hệ:
   - User 1-1 CustomerProfile
   - User 1-1 DriverProfile
   - CustomerProfile 1-N DeliveryOrder
   - DriverProfile 1-N DeliveryOrder
   - DeliveryOrder 1-N TrackingEvent
   - DeliveryOrder 1-N Payment
   - DeliveryOrder N-N Voucher thông qua OrderVoucher
   - User 1-N Notification
   - DeliveryOrder 1-N Notification
4. Code phải render được trên Mermaid Live Editor.
```

## 3.7. Mermaid ERD Code

```mermaid
erDiagram
    USERS {
        long id PK
        string name
        string email
        string phone
        string password_hash
        string role
        string status
        datetime created_at
    }

    CUSTOMER_PROFILES {
        long id PK
        long user_id FK
        string customer_type
        string default_address
    }

    DRIVER_PROFILES {
        long id PK
        long user_id FK
        string license_no
        string vehicle_type
        decimal current_lat
        decimal current_lng
        string availability_status
    }

    DELIVERY_ORDERS {
        long id PK
        string order_code
        long customer_id FK
        long driver_id FK
        string pickup_address
        string dropoff_address
        decimal distance_km
        decimal weight_kg
        boolean is_bulky
        string status
        decimal base_distance_fee
        decimal weight_surcharge
        decimal discount_amount
        decimal total_fee
        datetime created_at
    }

    PRICING_RULES {
        long id PK
        string name
        string rule_type
        decimal value
        boolean active
    }

    VOUCHERS {
        long id PK
        string code
        string discount_type
        decimal max_discount
        string condition_note
        boolean active
        datetime expired_at
    }

    ORDER_VOUCHERS {
        long order_id FK
        long voucher_id FK
        decimal discount_amount
    }

    TRACKING_EVENTS {
        long id PK
        long order_id FK
        string status
        decimal lat
        decimal lng
        string message
        datetime created_at
    }

    PAYMENTS {
        long id PK
        long order_id FK
        string method
        decimal amount
        string status
        string transaction_ref
        datetime paid_at
    }

    NOTIFICATIONS {
        long id PK
        long user_id FK
        long order_id FK
        string channel
        string title
        string content
        string status
        datetime created_at
    }

    USERS ||--o| CUSTOMER_PROFILES : has
    USERS ||--o| DRIVER_PROFILES : has

    CUSTOMER_PROFILES ||--o{ DELIVERY_ORDERS : creates
    DRIVER_PROFILES ||--o{ DELIVERY_ORDERS : delivers

    DELIVERY_ORDERS ||--o{ TRACKING_EVENTS : has
    DELIVERY_ORDERS ||--o{ PAYMENTS : has
    DELIVERY_ORDERS ||--o{ ORDER_VOUCHERS : uses
    VOUCHERS ||--o{ ORDER_VOUCHERS : applied_to

    USERS ||--o{ NOTIFICATIONS : receives
    DELIVERY_ORDERS ||--o{ NOTIFICATIONS : triggers
```

---
