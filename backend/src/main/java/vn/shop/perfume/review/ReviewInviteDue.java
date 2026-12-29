package vn.shop.perfume.review;

import java.util.List;

/** Tới hạn mời khách đánh giá đơn đã giao. Module integration chuyển sang n8n để gửi email. */
public record ReviewInviteDue(String code, String email, String customerName, List<String> products, String link) {}
