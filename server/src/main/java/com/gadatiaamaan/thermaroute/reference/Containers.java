package com.gadatiaamaan.thermaroute.reference;

import com.gadatiaamaan.thermaroute.reference.ContainerType.Kind;
import java.util.List;
import java.util.NoSuchElementException;

/** The packaging in the simulation. The figures are typical of products sold for each use, not of one product. */
public final class Containers {

    public static final ContainerType BLANKET = new ContainerType("BLANKET", "Thermal blanket", Kind.BLANKET,
            TemperatureClass.ROOM, 20, 1.5, 0, 0);
    public static final ContainerType BOX_48 = new ContainerType("BOX_48", "Passive box, 48 hours", Kind.PASSIVE,
            TemperatureClass.REFRIGERATED, 5, 5, 48, 0.2);
    public static final ContainerType BOX_96 = new ContainerType("BOX_96", "Passive box, 96 hours", Kind.PASSIVE,
            TemperatureClass.REFRIGERATED, 5, 8, 96, 0.2);
    public static final ContainerType FROZEN_BOX = new ContainerType("FROZEN_BOX", "Frozen box, 72 hours",
            Kind.PASSIVE, TemperatureClass.FROZEN, -20, 8, 72, 0.2);
    public static final ContainerType ACTIVE = new ContainerType("ACTIVE", "Active container", Kind.ACTIVE,
            TemperatureClass.REFRIGERATED, 5, 10, 100, 0);

    public static final List<ContainerType> ALL = List.of(BLANKET, BOX_48, BOX_96, FROZEN_BOX, ACTIVE);

    private Containers() {
    }

    public static ContainerType get(String code) {
        return ALL.stream().filter(type -> type.code().equals(code)).findFirst()
                .orElseThrow(() -> new NoSuchElementException("No container " + code));
    }
}
