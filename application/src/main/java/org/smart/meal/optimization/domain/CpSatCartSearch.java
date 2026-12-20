package org.smart.meal.optimization.domain;

import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import com.google.ortools.sat.LinearExpr;
import com.google.ortools.sat.LinearExprBuilder;
import com.google.ortools.sat.Literal;
import org.smart.meal.pricing.PurchaseStore;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.smart.meal.optimization.domain.CartOptimizer.cents;

/** Redistribute the items of one promising set of stores. All costs are in integer cents. */
final class CpSatCartSearch {
    private record Assignment(CartLine line, BoolVar selected) {}

    private final CpModel model = new CpModel();
    private final Map<UUID, List<Literal>> byItem = new LinkedHashMap<>();
    private final Map<PurchaseStore, List<Assignment>> byStore = new LinkedHashMap<>();
    private final LinearExprBuilder cost = LinearExpr.newBuilder();
    private final BigDecimal visitPenalty;

    CpSatCartSearch(List<StoreCart> stores, BigDecimal visitPenalty) {
        this.visitPenalty = visitPenalty;
        stores.forEach(this::addStore);
        byItem.values().forEach(model::addExactlyOne);
        model.minimize(cost);
    }

    private void addStore(StoreCart cart) {
        PurchaseStore store = cart.store();
        List<Assignment> assignments = new ArrayList<>();
        LinearExprBuilder count = LinearExpr.newBuilder();
        LinearExprBuilder goods = LinearExpr.newBuilder();
        for (CartLine line : cart.lines()) {
            BoolVar take = model.newBoolVar("");
            count.add(take);
            assignments.add(new Assignment(line, take));
            byItem.computeIfAbsent(line.item().itemId(), id -> new ArrayList<>()).add(take);
            goods.addTerm(take, cents(line.cost()));
        }
        byStore.put(store, assignments);
        model.addGreaterOrEqual(count, 1);
        cost.add(goods);
        if (store.online() && store.minOrder() != null) {
            model.addGreaterOrEqual(goods, cents(store.minOrder()));
        }

        // Fixed fees are constant within a store set. Only conditional delivery affects allocation.
        long fee = cents(StoreCart.fixedCost(store, visitPenalty));
        if (fee != 0 && store.online() && store.freeDeliveryFrom() != null) {
            long threshold = cents(store.freeDeliveryFrom());
            BoolVar paid = model.newBoolVar("");
            model.addGreaterOrEqual(goods, threshold).onlyEnforceIf(paid.not());
            model.addLessThan(goods, threshold).onlyEnforceIf(paid);
            cost.addTerm(paid, fee);
        }
    }

    /** Returns true if the shared deadline prevented proof of optimality or infeasibility. */
    boolean solve(long deadline, Consumer<CartOption> accept) {
        CpSolver solver = new CpSolver();
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
            return true;
        }
        solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(remaining / 1e9);
        CpSolverStatus status = solver.solve(model);
        if (status == CpSolverStatus.MODEL_INVALID) {
            throw new IllegalStateException(solver.getSolutionInfo());
        }
        if (status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE) {
            List<StoreCart> carts = new ArrayList<>();
            byStore.forEach((store, assignments) -> {
                List<CartLine> lines = assignments.stream().filter(a -> solver.booleanValue(a.selected()))
                        .map(Assignment::line).toList();
                carts.add(StoreCart.of(store, lines, visitPenalty));
            });
            accept.accept(CartOption.of(carts));
        }
        return status == CpSolverStatus.UNKNOWN || status == CpSolverStatus.FEASIBLE;
    }
}
