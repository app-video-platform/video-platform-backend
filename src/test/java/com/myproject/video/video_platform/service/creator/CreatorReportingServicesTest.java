package com.myproject.video.video_platform.service.creator;

import com.myproject.video.video_platform.common.enums.commerce.CommerceOrderStatus;
import com.myproject.video.video_platform.common.enums.entitlement.EntitlementSource;
import com.myproject.video.video_platform.common.enums.entitlement.EntitlementStatus;
import com.myproject.video.video_platform.common.enums.products.ProductType;
import com.myproject.video.video_platform.entity.commerce.CommerceOrder;
import com.myproject.video.video_platform.entity.commerce.CommerceOrderItem;
import com.myproject.video.video_platform.entity.entitlement.ProductEntitlement;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.exception.product.ResourceNotFoundException;
import com.myproject.video.video_platform.repository.creator.CreatorReportingQueryRepository;
import com.myproject.video.video_platform.service.user.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class CreatorReportingServicesTest {
    private static final UUID CREATOR_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-08-22T12:00:00Z");

    @Mock
    private CurrentUserService currentUserService;
    @Mock
    private CreatorReportingQueryRepository reportingRepository;

    private CreatorSalesService salesService;
    private CreatorCustomersService customersService;
    private CreatorAnalyticsService analyticsService;
    private CreatorDashboardService dashboardService;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        salesService = new CreatorSalesService(currentUserService, reportingRepository, clock);
        customersService = new CreatorCustomersService(currentUserService, reportingRepository);
        analyticsService = new CreatorAnalyticsService(currentUserService, reportingRepository, clock);
        dashboardService = new CreatorDashboardService(currentUserService, reportingRepository, clock);
        lenient().when(currentUserService.getCurrentUserId()).thenReturn(CREATOR_ID);
    }

    @Test
    void salesUsesEventWindowsAndReturnsAuthoritativeMultiItemOrders() {
        User buyer = user("Maya", "Buyer", "maya@example.test");
        CommerceOrder paid = order(buyer, CommerceOrderStatus.PAID, "2026-08-20T10:00:00Z", 12_000,
                item("Course", ProductType.COURSE, 7_000), item("Toolkit", ProductType.DOWNLOAD, 5_000));
        paid.setPaidAt(Instant.parse("2026-08-20T10:01:00Z"));
        CommerceOrder refunded = order(buyer, CommerceOrderStatus.REFUNDED, "2026-08-19T10:00:00Z", 4_900,
                item("Old toolkit", ProductType.DOWNLOAD, 4_900));
        refunded.setPaidAt(Instant.parse("2026-08-19T10:01:00Z"));
        refunded.setRefundedAt(Instant.parse("2026-08-21T09:00:00Z"));
        CommerceOrder failed = order(user("Only", "Failed", "failed@example.test"), CommerceOrderStatus.FAILED,
                "2026-08-20T08:00:00Z", 2_000, item("Course", ProductType.COURSE, 2_000));
        failed.setFailedAt(Instant.parse("2026-08-20T08:01:00Z"));
        CommerceOrder expired = order(buyer, CommerceOrderStatus.EXPIRED, "2026-08-20T08:00:00Z", 1_000,
                item("Expired", ProductType.DOWNLOAD, 1_000));
        stub(List.of(paid, refunded, failed, expired), List.of());

        var summary = salesService.summary("7d");
        assertEquals("EUR 120", summary.metrics().get(0).value());
        assertEquals("1", summary.metrics().get(1).value());
        assertEquals("EUR 49", summary.metrics().get(2).value());
        assertEquals("1", summary.metrics().get(3).value());

        var page = salesService.orders(0, 10, null, "all", null, "7d", "newest");
        assertEquals(3, page.totalElements());
        var multi = page.content().stream().filter(value -> value.id().equals(paid.getId().toString())).findFirst().orElseThrow();
        assertEquals(2, multi.items().size());
        assertNull(multi.product());
        assertEquals(buyer.getUserId().toString(), multi.customer().id());
        var failedResult = page.content().stream().filter(value -> value.id().equals(failed.getId().toString())).findFirst().orElseThrow();
        assertNull(failedResult.customer().id());
        assertEquals(1, salesService.orders(0, 10, "failed@example", "failed", null, "7d", "amount-asc").totalElements());
        assertEquals(1, salesService.orders(0, 10, null, "all",
                paid.getItems().get(0).getProductId().toString(), "7d", "newest").totalElements());
        assertEquals(3, salesService.orders(0, 1, null, "all", null, "7d", "newest").totalPages());
        assertThrows(ResourceNotFoundException.class, () -> salesService.order(UUID.randomUUID()));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"today, 1", "7d, 7", "30d, 30", "90d, 90"})
    void salesUsesUtcEventWindowsAndEqualPreviousPeriod(String period, int days) {
        CreatorSalesService sales = new CreatorSalesService(currentUserService, reportingRepository,
                Clock.fixed(NOW, ZoneOffset.ofHours(14)));
        Instant end = Instant.parse("2026-08-23T00:00:00Z");
        Instant start = end.minus(days, ChronoUnit.DAYS);
        Instant previousStart = start.minus(days, ChronoUnit.DAYS);
        User buyer = user("Window", "Buyer", "sales-window@example.test");
        CommerceOrder current = paidOrder(buyer, start.minusSeconds(60), start, 5_000);
        CommerceOrder previous = paidOrder(buyer, previousStart, previousStart, 1_000);
        CommerceOrder tooEarly = paidOrder(buyer, previousStart.minusSeconds(1), previousStart.minusSeconds(1), 9_000);
        CommerceOrder tooLate = paidOrder(buyer, end, end, 8_000);
        CommerceOrder refund = order(buyer, CommerceOrderStatus.REFUNDED, start.minusSeconds(60).toString(), 1_500,
                item("Refunded", ProductType.COURSE, 1_500));
        refund.setPaidAt(start.minusSeconds(30));
        refund.setRefundedAt(end.minusSeconds(1));
        CommerceOrder failure = order(buyer, CommerceOrderStatus.FAILED, start.minusSeconds(60).toString(), 700,
                item("Failed", ProductType.COURSE, 700));
        failure.setFailedAt(start);
        stub(List.of(current, previous, tooEarly, tooLate, refund, failure), List.of());

        var summary = sales.summary(period);
        assertEquals(period, summary.period());
        assertEquals(List.of("EUR 50", "1", "EUR 15", "1"),
                summary.metrics().stream().map(metric -> metric.value()).toList());
        assertEquals("+400%", summary.metrics().get(0).comparison());
        assertEquals("No change", summary.metrics().get(1).comparison());
        assertEquals("unfavorable", summary.metrics().get(2).sentiment());
        assertEquals("unfavorable", summary.metrics().get(3).sentiment());
        assertTrue(sales.orders(0, 6, null, "all", null, period, "newest").empty());
    }

    @Test
    void salesHidesPendingAtExpiryAndKeepsLivePendingWithoutPaidTotals() {
        User buyer = user("Pending", "Buyer", "pending-window@example.test");
        CommerceOrder live = order(buyer, CommerceOrderStatus.PENDING, NOW.toString(), 1_000,
                item("Live", ProductType.COURSE, 1_000));
        CommerceOrder expired = order(buyer, CommerceOrderStatus.EXPIRED, NOW.toString(), 2_000,
                item("Expired", ProductType.COURSE, 2_000));
        CommerceOrder overdue = order(buyer, CommerceOrderStatus.PENDING, NOW.minusSeconds(60).toString(), 3_000,
                item("Overdue", ProductType.COURSE, 3_000));
        live.setExpiresAt(NOW.plusSeconds(1));
        overdue.setExpiresAt(NOW);
        stub(List.of(live, expired, overdue), List.of());

        var page = salesService.orders(0, 6, null, "all", null, "today", "newest");
        assertEquals(List.of(live.getId().toString()), page.content().stream().map(order -> order.id()).toList());
        assertEquals("pending", salesService.order(live.getId()).status());
        assertThrows(ResourceNotFoundException.class, () -> salesService.order(overdue.getId()));
        assertThrows(ResourceNotFoundException.class, () -> salesService.order(expired.getId()));
        assertEquals(List.of("EUR 0", "0", "EUR 0", "0"),
                salesService.summary("today").metrics().stream().map(metric -> metric.value()).toList());
    }

    @Test
    void customerPopulationIncludesFreeAccessAndExcludesFailedOnlyUsers() {
        User freeUser = user("Free", null, "free@example.test");
        User failedUser = user("Failed", "Only", "failed@example.test");
        UUID productId = UUID.randomUUID();
        ProductEntitlement free = entitlement(freeUser, productId, EntitlementSource.FREE_ENROLLMENT);
        CommerceOrder failed = order(failedUser, CommerceOrderStatus.FAILED, "2026-08-20T08:00:00Z", 2_000,
                itemWithId(productId, "Course", ProductType.COURSE, 2_000));
        failed.setFailedAt(Instant.parse("2026-08-20T08:01:00Z"));
        CommerceOrder refunded = order(freeUser, CommerceOrderStatus.REFUNDED, "2026-08-17T08:00:00Z", 3_000,
                itemWithId(productId, "Course", ProductType.COURSE, 3_000));
        refunded.setPaidAt(Instant.parse("2026-08-17T08:01:00Z"));
        refunded.setRefundedAt(Instant.parse("2026-08-19T08:01:00Z"));
        stub(List.of(failed, refunded), List.of(free));

        var page = customersService.customers(0, 10, null, "buyer", null, "none", "name-asc");
        assertEquals(1, page.totalElements());
        assertEquals(freeUser.getUserId().toString(), page.content().get(0).id());
        assertEquals("Free", page.content().get(0).name());
        var detail = customersService.customer(freeUser.getUserId());
        assertEquals("Free", detail.name());
        assertEquals("free", detail.access().get(0).source());
        assertEquals("buyer", detail.relationshipStatus());
        assertEquals("none", detail.membershipState());
        assertEquals(Instant.parse("2026-08-17T08:01:00Z"), detail.purchases().get(0).purchasedAt());
        assertTrue(detail.activity().stream().anyMatch(activity -> activity.label().equals("Purchase completed")));
        assertTrue(detail.activity().stream().anyMatch(activity -> activity.label().equals("Order refunded")));
        assertEquals(1, customersService.customers(0, 10, null, "all", productId.toString(),
                "all", "last-activity-desc").totalElements());
        assertTrue(customersService.customers(0, 10, null, "active-member", null, "all", null).empty());
        assertThrows(ResourceNotFoundException.class, () -> customersService.customer(failedUser.getUserId()));
    }

    @Test
    void revokedOnlyAccessRemainsACustomerWithNoSpendOrActiveProducts() {
        User customer = user("Revoked", "Only", "revoked-only@example.test");
        ProductEntitlement revoked = entitlement(customer, UUID.randomUUID(), EntitlementSource.FREE_ENROLLMENT);
        revoked.setStatus(EntitlementStatus.REVOKED);
        revoked.setRevokedAt(NOW);
        stub(List.of(), List.of(revoked));

        var page = customersService.customers(0, 10, null, "buyer", null, "none", "name-asc");
        assertEquals(1, page.totalElements());
        assertEquals(customer.getUserId().toString(), page.content().get(0).id());
        var detail = customersService.customer(customer.getUserId());
        assertEquals(0, detail.totalSpendCents());
        assertEquals(0, detail.ordersCount());
        assertEquals(0, detail.activeAccessCount());
        assertEquals("buyer", detail.relationshipStatus());
        assertEquals("none", detail.membershipState());
        assertEquals("free", detail.access().get(0).source());
        assertEquals("revoked", detail.access().get(0).status());
        assertTrue(detail.purchases().isEmpty());
    }

    @Test
    void customerActivityKeepsLatestTwentyAndTheEarliestRelationship() {
        User customer = user("Activity", "Buyer", "activity@example.test");
        List<CommerceOrder> orders = new ArrayList<>();
        for (int index = 0; index < 25; index++) {
            Instant event = NOW.minus(25 - index, ChronoUnit.DAYS);
            orders.add(paidOrder(customer, event, event, 1_000));
        }
        ProductEntitlement oldGrant = entitlement(customer, UUID.randomUUID(), EntitlementSource.FREE_ENROLLMENT);
        Instant firstRelationship = NOW.minus(200, ChronoUnit.DAYS);
        oldGrant.setCreatedAt(firstRelationship);
        oldGrant.setStatus(EntitlementStatus.REVOKED);
        oldGrant.setRevokedAt(NOW.minusSeconds(5));
        stub(orders, List.of(oldGrant));

        var detail = customersService.customer(customer.getUserId());
        assertEquals(firstRelationship, detail.customerSince());
        assertEquals(NOW.minusSeconds(5), detail.lastActivityAt());
        assertEquals(20, detail.activity().size());
        assertEquals("access-revoke-" + oldGrant.getId(), detail.activity().get(0).id());
        for (int index = 1; index < 20; index++) {
            CommerceOrder order = orders.get(25 - index);
            assertEquals("order-" + order.getId() + "-paid", detail.activity().get(index).id());
            assertEquals("Purchase completed", detail.activity().get(index).label());
            assertEquals(order.getPaidAt(), detail.activity().get(index).occurredAt());
        }
        assertEquals(25_000, detail.totalSpendCents());
        assertEquals(25, detail.ordersCount());
    }

    @Test
    void analyticsReturnsDeterministicBucketsAndTruthfulEmptyMembershipData() {
        User buyer = user("Paid", "Buyer", "paid@example.test");
        CommerceOrder paid = order(buyer, CommerceOrderStatus.PAID, "2026-08-20T10:00:00Z", 10_000,
                item("Course", ProductType.COURSE, 10_000));
        paid.setPaidAt(Instant.parse("2026-08-20T10:01:00Z"));
        stub(List.of(paid), List.of());

        var sevenDays = analyticsService.overview("7d");
        assertEquals(7, sevenDays.performance().series().size());
        assertEquals(10_000, sevenDays.performance().series().stream().mapToLong(point -> point.revenue()).sum());
        assertEquals(1, sevenDays.products().get(0).orders());
        assertNull(sevenDays.memberships().summary());
        assertTrue(sevenDays.memberships().series().isEmpty());

        var ninetyDays = analyticsService.overview("90d");
        assertEquals(13, ninetyDays.performance().series().size());
        assertThrows(IllegalArgumentException.class, () -> analyticsService.overview("today"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"7d, 7, 7, 6", "30d, 30, 30, 29", "90d, 90, 13, 84"})
    void analyticsReconcilesUtcBucketEdgesAndZeroBuckets(String period, int days, int points, int lastStartOffset) {
        CreatorAnalyticsService analytics = new CreatorAnalyticsService(currentUserService, reportingRepository,
                Clock.fixed(NOW, ZoneOffset.ofHours(14)));
        Instant end = Instant.parse("2026-08-23T00:00:00Z");
        Instant start = end.minus(days, ChronoUnit.DAYS);
        Instant lastStart = start.plus(lastStartOffset, ChronoUnit.DAYS);
        User first = user("First", "Buyer", "first-window@example.test");
        User last = user("Last", "Buyer", "last-window@example.test");
        User previous = user("Previous", "Buyer", "previous-window@example.test");
        CommerceOrder firstPaid = paidOrder(first, start.minusSeconds(60), start, 1_000);
        CommerceOrder lastPaid = paidOrder(last, lastStart, lastStart, 2_000);
        CommerceOrder prior = paidOrder(previous, start.minusSeconds(1), start.minusSeconds(1), 3_000);
        CommerceOrder future = paidOrder(previous, end, end, 4_000);
        CommerceOrder refunded = order(previous, CommerceOrderStatus.REFUNDED, start.minusSeconds(60).toString(), 500,
                item("Refunded Product", ProductType.COURSE, 500));
        refunded.setPaidAt(start.minusSeconds(30));
        refunded.setRefundedAt(end.minusSeconds(1));
        CommerceOrder failed = order(previous, CommerceOrderStatus.FAILED, start.minusSeconds(60).toString(), 600,
                item("Failed Product", ProductType.COURSE, 600));
        failed.setFailedAt(start);
        stub(List.of(firstPaid, lastPaid, prior, future, refunded, failed), List.of());

        var overview = analytics.overview(period);
        var series = overview.performance().series();
        assertEquals(points, series.size());
        assertEquals(1_000, series.get(0).revenue());
        assertEquals(1, series.get(0).failedPayments());
        assertEquals(2_000, series.get(points - 1).revenue());
        assertEquals(1, series.get(points - 1).refunds());
        assertTrue(series.subList(1, points - 1).stream().allMatch(point ->
                point.revenue() == 0 && point.orders() == 0 && point.customers() == 0
                        && point.refunds() == 0 && point.failedPayments() == 0));
        assertEquals(series, overview.customerGrowth().series());
        assertEquals(series, overview.paymentHealth().series());
        assertEquals(3_000, series.stream().mapToLong(point -> point.revenue()).sum());
        assertEquals(2, series.stream().mapToLong(point -> point.orders()).sum());
        assertEquals(2, series.stream().mapToLong(point -> point.customers()).sum());
        assertEquals(List.of("EUR 30", "2", "3"), overview.metrics().stream().map(metric -> metric.value()).toList());
        assertEquals(0.0, overview.performance().revenueDelta());
        assertEquals(100.0, overview.performance().orderDelta());
        assertEquals(3, overview.customerGrowth().summary().totalCustomers());
        assertEquals(2, overview.customerGrowth().summary().newCustomers());
        assertEquals(List.of("33.3%", "1"), overview.paymentHealth().metrics().stream().map(metric -> metric.value()).toList());
    }

    @Test
    void emptyAnalyticsReportsZeroMetricsAndFiniteComparisons() {
        stub(List.of(), List.of());

        var overview = analyticsService.overview("30d");
        assertEquals(List.of("EUR 0", "0", "0"), overview.metrics().stream().map(metric -> metric.value()).toList());
        assertEquals(0.0, overview.performance().revenueDelta());
        assertEquals(0.0, overview.performance().orderDelta());
        assertEquals(List.of("0.0%", "0"), overview.paymentHealth().metrics().stream().map(metric -> metric.value()).toList());
        assertTrue(overview.products().isEmpty());
        assertTrue(overview.metrics().stream().allMatch(metric -> metric.comparison().equals("No change")));
    }

    @Test
    void dashboardUsesThirtyDayReportingAndMarksMembershipsUnavailable() {
        User buyer = user("Paid", "Buyer", "paid@example.test");
        CommerceOrder paid = order(buyer, CommerceOrderStatus.PAID, "2026-08-20T10:00:00Z", 10_000,
                item("Course", ProductType.COURSE, 10_000));
        paid.setPaidAt(Instant.parse("2026-08-20T10:01:00Z"));
        stub(List.of(paid), List.of());

        var dashboard = dashboardService.summary();

        assertEquals("EUR 100", dashboard.metrics().get(0).value());
        assertEquals("1", dashboard.metrics().get(1).value());
        assertEquals("unavailable", dashboard.metrics().get(3).state());
        assertEquals("sale", dashboard.activities().get(0).kind());
        assertEquals(1, dashboard.topProducts().size());
        assertEquals(100.0, dashboard.topProducts().get(0).revenueShare());
    }

    @Test
    void invalidFiltersAndPaginationAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> salesService.orders(-1, 10, null, "all", null, "7d", "newest"));
        assertThrows(IllegalArgumentException.class,
                () -> salesService.orders(0, 101, null, "all", null, "7d", "newest"));
        assertThrows(IllegalArgumentException.class,
                () -> customersService.customers(0, 10, null, "unknown", null, "all", null));
    }

    private void stub(List<CommerceOrder> orders, List<ProductEntitlement> entitlements) {
        when(reportingRepository.load(CREATOR_ID)).thenReturn(new CreatorReportingQueryRepository.ReportingData(
                orders, List.of(), entitlements, Map.of()));
    }

    private static User user(String firstName, String lastName, String email) {
        User user = new User();
        user.setUserId(UUID.randomUUID());
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setEmail(email);
        return user;
    }

    private static CommerceOrder order(
            User buyer, CommerceOrderStatus status, String createdAt, long total, CommerceOrderItem... items
    ) {
        CommerceOrder order = new CommerceOrder();
        order.setId(UUID.randomUUID());
        order.setBuyer(buyer);
        order.setStatus(status);
        order.setCurrency("EUR");
        order.setSubtotalMinor(total);
        order.setTotalMinor(total);
        order.setCreatedAt(Instant.parse(createdAt));
        order.setExpiresAt(Instant.parse(createdAt).plusSeconds(3_600));
        for (CommerceOrderItem item : items) order.addItem(item);
        return order;
    }

    private static CommerceOrderItem item(String name, ProductType type, long amount) {
        return itemWithId(UUID.randomUUID(), name, type, amount);
    }

    private static CommerceOrder paidOrder(User buyer, Instant createdAt, Instant paidAt, long total) {
        CommerceOrder order = order(buyer, CommerceOrderStatus.PAID, createdAt.toString(), total,
                item("Paid Course", ProductType.COURSE, total));
        order.setPaidAt(paidAt);
        return order;
    }

    private static CommerceOrderItem itemWithId(UUID productId, String name, ProductType type, long amount) {
        CommerceOrderItem item = new CommerceOrderItem();
        item.setId(UUID.randomUUID());
        item.setProductId(productId);
        item.setProductName(name);
        item.setProductType(type);
        item.setUnitAmountMinor(amount);
        item.setLineTotalMinor(amount);
        item.setQuantity(1);
        return item;
    }

    private static ProductEntitlement entitlement(User user, UUID productId, EntitlementSource source) {
        ProductEntitlement entitlement = new ProductEntitlement();
        entitlement.setId(UUID.randomUUID());
        entitlement.setUser(user);
        entitlement.setProductId(productId);
        entitlement.setProductType(ProductType.COURSE);
        entitlement.setStatus(EntitlementStatus.ACTIVE);
        entitlement.setSource(source);
        entitlement.setCreatedAt(Instant.parse("2026-08-18T10:00:00Z"));
        return entitlement;
    }
}
