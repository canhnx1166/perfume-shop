package vn.shop.perfume.promotion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.shop.perfume.promotion.DealPricer.Row;
import vn.shop.perfume.promotion.DealService.DealPrice;
import vn.shop.perfume.promotion.DealService.Line;

class DealPricerTest {
    static Row main(long deal, long variant, int maxPerMain) { return new Row(deal, "D" + deal, "ADD_ON", 0, 0, maxPerMain, variant, "MAIN", null); }
    static Row addOn(long deal, long variant, int maxPerMain, long price) { return new Row(deal, "D" + deal, "ADD_ON", 0, 0, maxPerMain, variant, "ADD_ON", price); }
    static Row combo(long deal, long variant, int minQty, int percent) { return new Row(deal, "D" + deal, "COMBO", minQty, percent, 0, variant, "COMBO", null); }

    @Test
    @DisplayName("Mua kèm: không có sản phẩm chính thì không có giá deal; suất = số sản phẩm chính x giới hạn")
    void addOnNeedsMainAndIsLimited() {
        List<Row> rows = List.of(main(1, 10, 1), addOn(1, 20, 1, 50));
        assertThat(DealPricer.allocate(rows, List.of(new Line(20, 1, 100)))).isEmpty();
        Map<Long, DealPrice> r = DealPricer.allocate(rows, List.of(new Line(10, 2, 1000), new Line(20, 5, 100)));
        assertThat(r).containsOnlyKeys(20L);
        assertThat(r.get(20L).unitPrice()).isEqualTo(50);
        assertThat(r.get(20L).units()).isEqualTo(2);
    }

    @Test
    @DisplayName("Mua kèm: suất ít hơn số món thì dành cho món giảm nhiều nhất")
    void addOnPrefersBiggestSaving() {
        List<Row> rows = List.of(main(1, 10, 1), addOn(1, 20, 1, 90), addOn(1, 30, 1, 40));
        assertThat(DealPricer.allocate(rows, List.of(new Line(10, 1, 1000), new Line(20, 1, 100), new Line(30, 1, 100))))
                .containsOnlyKeys(30L);
    }

    @Test
    @DisplayName("Combo: đủ số lượng (kể cả cùng một SKU) thì cả nhóm giảm")
    void comboThreshold() {
        List<Row> rows = List.of(combo(2, 10, 2, 10), combo(2, 20, 2, 10));
        assertThat(DealPricer.allocate(rows, List.of(new Line(10, 1, 1000)))).isEmpty();
        assertThat(DealPricer.allocate(rows, List.of(new Line(10, 2, 1000))).get(10L).unitPrice()).isEqualTo(900);
        assertThat(DealPricer.allocate(rows, List.of(new Line(10, 1, 1000), new Line(20, 1, 500)))).containsOnlyKeys(10L, 20L);
    }

    @Test
    @DisplayName("Nhiều deal trên một biến thể: không cộng dồn, lấy deal tiết kiệm nhất; giá thường giảm dưới giá deal thì bỏ qua")
    void bestDealWins() {
        List<Row> rows = List.of(combo(2, 20, 2, 10), main(1, 10, 2), addOn(1, 20, 2, 50));
        DealPrice p = DealPricer.allocate(rows, List.of(new Line(10, 1, 1000), new Line(20, 2, 100))).get(20L);
        assertThat(p.dealId()).isEqualTo(1);
        assertThat(DealPricer.allocate(List.of(main(1, 10, 1), addOn(1, 20, 1, 50)),
                List.of(new Line(10, 1, 1000), new Line(20, 1, 40)))).isEmpty();
    }
}
