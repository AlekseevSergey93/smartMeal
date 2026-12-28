package org.smart.meal.optimization;

import java.math.BigDecimal;
import java.util.List;

/**
 * One way to buy the list: a set of stores and the products bought in each. Amounts in EUR.
 *
 * @param total      goods + store costs
 * @param storeCosts delivery of online orders and visit penalties of offline stores
 * @param savings    difference from the single-store price, null for a different selection of items
 * @param missing    requested positions outside this option's total
 */
public record CartOptionResponse(BigDecimal total, BigDecimal goods, BigDecimal storeCosts, BigDecimal savings,
                                 List<StoreCartResponse> stores, List<MissingItemResponse> missing) {
}
