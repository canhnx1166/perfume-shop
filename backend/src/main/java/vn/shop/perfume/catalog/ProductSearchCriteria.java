package vn.shop.perfume.catalog;

public record ProductSearchCriteria(String q, String brand, String category, Gender gender, Concentration concentration,
                                    String note, VariantType type, Long minPrice, Long maxPrice,
                                    Boolean flashSale, Boolean inStock, Double minRating,
                                    String sort, int page, int size) {}
