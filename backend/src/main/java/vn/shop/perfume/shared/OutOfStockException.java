package vn.shop.perfume.shared;

import org.springframework.http.HttpStatus;

public class OutOfStockException extends ApiException {
    private final String sku;

    public OutOfStockException(String sku) {
        super(HttpStatus.CONFLICT, "Hết hàng", "Sản phẩm " + sku + " không đủ tồn kho");
        this.sku = sku;
    }

    public String sku() { return sku; }
}
