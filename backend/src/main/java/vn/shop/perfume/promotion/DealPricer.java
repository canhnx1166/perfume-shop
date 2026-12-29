package vn.shop.perfume.promotion;

import java.util.*;

/** Tính suất giá deal cho một giỏ/đơn. Thuần Java (không DB) để test dễ. */
final class DealPricer {
    private DealPricer() {}

    /** Một biến thể trong một deal đang chạy. */
    record Row(long dealId, String dealName, String type, int minQty, int percent, int maxPerMain,
               long variantId, String role, Long dealPrice) {}

    /** Mỗi biến thể nhận tối đa một deal: deal tiết kiệm nhiều nhất so với giá thường. */
    static Map<Long, DealService.DealPrice> allocate(List<Row> rows, Collection<DealService.Line> lines) {
        Map<Long, DealService.Line> byVariant = new HashMap<>();
        lines.forEach(l -> byVariant.put(l.variantId(), l));
        Map<Long, List<Row>> byDeal = new TreeMap<>();
        rows.stream().filter(r -> byVariant.containsKey(r.variantId()))
                .forEach(r -> byDeal.computeIfAbsent(r.dealId(), k -> new ArrayList<>()).add(r));

        Map<Long, DealService.DealPrice> best = new HashMap<>();
        for (List<Row> deal : byDeal.values()) {
            Map<Long, DealService.DealPrice> found = "COMBO".equals(deal.getFirst().type())
                    ? combo(deal, byVariant) : addOn(deal, byVariant);
            found.forEach((variantId, p) -> best.merge(variantId, p, (a, b) ->
                    saving(b, byVariant.get(variantId)) > saving(a, byVariant.get(variantId)) ? b : a));
        }
        return best;
    }

    private static Map<Long, DealService.DealPrice> combo(List<Row> deal, Map<Long, DealService.Line> lines) {
        int qty = deal.stream().mapToInt(r -> lines.get(r.variantId()).qty()).sum();
        if (qty < deal.getFirst().minQty()) return Map.of();
        Map<Long, DealService.DealPrice> out = new HashMap<>();
        for (Row r : deal) {
            DealService.Line l = lines.get(r.variantId());
            long unit = l.price() - l.price() * r.percent() / 100;
            out.put(r.variantId(), new DealService.DealPrice(r.dealId(), r.dealName(), unit, l.qty()));
        }
        return out;
    }

    private static Map<Long, DealService.DealPrice> addOn(List<Row> deal, Map<Long, DealService.Line> lines) {
        int slots = deal.stream().filter(r -> "MAIN".equals(r.role()))
                .mapToInt(r -> lines.get(r.variantId()).qty()).sum() * deal.getFirst().maxPerMain();
        // Suất có hạn: dành cho món giảm nhiều nhất trước
        List<Row> addOns = deal.stream()
                .filter(r -> "ADD_ON".equals(r.role()) && r.dealPrice() < lines.get(r.variantId()).price())
                .sorted(Comparator.comparingLong((Row r) -> r.dealPrice() - lines.get(r.variantId()).price())
                        .thenComparingLong(Row::variantId)).toList();
        Map<Long, DealService.DealPrice> out = new HashMap<>();
        for (Row r : addOns) {
            int units = Math.min(slots, lines.get(r.variantId()).qty());
            if (units <= 0) break;
            slots -= units;
            out.put(r.variantId(), new DealService.DealPrice(r.dealId(), r.dealName(), r.dealPrice(), units));
        }
        return out;
    }

    private static long saving(DealService.DealPrice p, DealService.Line l) { return (l.price() - p.unitPrice()) * p.units(); }
}
