package com.utm.registry.airspace.domain.engine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: SpatialGrid Hierarchical Tiers")
class SpatialGridTest {

    private record Item(int order, double[] bbox) {
    }

    @Test
    @DisplayName("Classifies small zones into fine cells, regional zones into coarse cells, and huge/unbounded zones into global overflow")
    void build_mixedSizes_routesZonesToExpectedHierarchyLevels() {
        Item local = new Item(0, new double[]{10.70, 10.74, 106.65, 106.69});
        Item regional = new Item(1, new double[]{10.00, 12.20, 106.00, 108.20});
        Item fir = new Item(2, new double[]{5.00, 18.00, 100.00, 114.00});
        Item unbounded = new Item(3, null);
        Item negativeHemi = new Item(4, new double[]{-34.10, -33.20, -58.90, -58.10});

        SpatialGrid<Item> grid = SpatialGrid.build(
                List.of(unbounded, fir, regional, local, negativeHemi), Item::bbox, Item::order);

        assertThat(grid.fineCellCount()).isGreaterThan(0);
        assertThat(grid.coarseCellCount()).isGreaterThan(0);
        assertThat(grid.globalOverflowSize()).isEqualTo(2);

        assertThat(grid.queryPoint(10.72, 106.67, Item::order))
                .containsExactly(local, regional, fir, unbounded);
        assertThat(grid.queryPoint(11.50, 107.50, Item::order))
                .containsExactly(regional, fir, unbounded);
        assertThat(grid.queryPoint(-33.50, -58.50, Item::order))
                .containsExactly(unbounded, negativeHemi);
        assertThat(grid.queryPoint(50.0, 10.0, Item::order))
                .containsExactly(fir, unbounded);
    }

    @Test
    @DisplayName("Handles non-finite queries, empty grids, and oversized query bboxes safely")
    void query_edgeCases_returnsSafeFallback() {
        assertThat(SpatialGrid.<Item>empty().queryPoint(10.0, 106.0, Item::order)).isEmpty();
        Item a = new Item(0, new double[]{10.0, 10.01, 106.0, 106.01});
        Item b = new Item(1, null);
        List<Item> all = List.of(a, b);
        SpatialGrid<Item> grid = SpatialGrid.build(all, Item::bbox, Item::order);

        assertThat(grid.queryPoint(Double.NaN, 106.0, Item::order)).containsExactly(b);
        assertThat(grid.queryBbox(0.0, 20.0, 90.0, 120.0, all, Item::order)).isSameAs(all);
    }
}
