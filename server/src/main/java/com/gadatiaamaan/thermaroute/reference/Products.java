package com.gadatiaamaan.thermaroute.reference;

import java.time.Duration;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * The medicines in the simulation.
 *
 * The label ranges are the standard ones for each kind of product. The hard limits and stability budgets are
 * example values in the range manufacturers publish, chosen so the simulation behaves realistically. They are
 * not guidance for any real product.
 */
public final class Products {

    public static final Product INSULIN = new Product("INSULIN", "Insulin pens", TemperatureClass.REFRIGERATED,
            2, 8, 0, 30, Duration.ofHours(24));
    public static final Product ANTIBODY = new Product("ANTIBODY", "Monoclonal antibody vials",
            TemperatureClass.REFRIGERATED, 2, 8, 0, 25, Duration.ofHours(8));
    public static final Product VACCINE = new Product("VACCINE", "Influenza vaccine", TemperatureClass.REFRIGERATED,
            2, 8, 0, 25, Duration.ofHours(4));
    public static final Product TABLETS = new Product("TABLETS", "Oncology tablets", TemperatureClass.ROOM,
            15, 25, 2, 30, Duration.ofHours(24));
    public static final Product FROZEN_VACCINE = new Product("FROZEN_VACCINE", "Frozen vaccine",
            TemperatureClass.FROZEN, -25, -15, -50, -5, Duration.ofHours(2));

    public static final List<Product> ALL = List.of(INSULIN, ANTIBODY, VACCINE, TABLETS, FROZEN_VACCINE);

    private Products() {
    }

    public static Product get(String code) {
        return ALL.stream().filter(product -> product.code().equals(code)).findFirst()
                .orElseThrow(() -> new NoSuchElementException("No product " + code));
    }
}
