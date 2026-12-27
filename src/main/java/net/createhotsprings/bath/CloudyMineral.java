package net.createhotsprings.bath;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.createhotsprings.spring.Constituent;
import net.createhotsprings.spring.SpringClassification;
import net.createhotsprings.spring.SpringType;
import net.minecraft.network.chat.Component;

/** The kinds of yunohana, each the mineral that clouds certain springs in nature. */
public enum CloudyMineral {
    /** Dissolves in any water and makes a sulfur spring of it. */
    SULFUR(0xF4F3E5, EnumSet.allOf(SpringType.class), Map.of()),
    /** Iron as its hydrogen carbonate, half as much again as an iron spring needs. */
    IRON(0xB4632F, EnumSet.of(SpringType.IRON), Map.of(Constituent.FERROUS, 270.0, Constituent.HYDROGEN_CARBONATE, 590.0)),
    /** Calcium with the three salts in equal parts, 1.1 g to the kilogram. */
    LIME(0xF2EEDC, EnumSet.of(SpringType.CHLORIDE, SpringType.HYDROGEN_CARBONATE, SpringType.SULFATE), Map.of(Constituent.CALCIUM, 3000.0,
        Constituent.CHLORIDE, 1769.0, Constituent.HYDROGEN_CARBONATE, 3045.0, Constituent.SULFATE, 2397.0)),
    /** Aluminium sulfate and the acid it makes, below pH 3. */
    ALUM(0xCDE8D2, EnumSet.of(SpringType.ACIDIC), Map.of(Constituent.HYDROGEN, 12.0, Constituent.ALUMINIUM, 100.0, Constituent.SULFATE, 1106.0)),
    /** Metasilicic acid, 70 mg to the kilogram. */
    SILICA(0xB6E0EC, EnumSet.of(SpringType.SIMPLE, SpringType.CARBON_DIOXIDE, SpringType.IODINE, SpringType.RADIOACTIVE),
        Map.of(Constituent.METASILICIC_ACID, 630.0));

    /** The millibuckets of water one of them would cloud through and through: four for a full 3×3 bath one block deep. */
    public static final double CLOUDED_PER_ITEM = 2250;

    private final int color;
    private final Set<SpringType> types;

    /** Milligrams that one of them dissolves in plain water: enough for a full 3×3 bath, nine kilograms, to count as its spring. */
    private final Map<Constituent, Double> minerals;

    CloudyMineral(int color, Set<SpringType> types, Map<Constituent, Double> minerals) {
        this.color = color;
        this.types = types;
        this.minerals = minerals;
    }

    public int color() {
        return color;
    }

    public Map<Constituent, Double> minerals() {
        return minerals;
    }

    /** Whether it can be stirred into this water. Plain water, without a spring in it, takes any of them. */
    public boolean suits(BathWater water) {
        return this == SULFUR || water.mainSpring().isEmpty() || water.analysis().map(SpringClassification::of).filter(this::suits).isPresent();
    }

    /** Whether a water of this analysis is one of the spring types it is for. */
    public boolean suits(SpringClassification spring) {
        return spring.types().stream().anyMatch(types::contains);
    }

    /** What the names of its item and blocks begin with: nothing for plain, sulfur yunohana. */
    public String prefix() {
        return this == SULFUR ? "" : name().toLowerCase(Locale.ROOT) + "_";
    }

    /** The spring types it is for, as a list to read. */
    public Component springs() {
        return list(types);
    }

    /** The spring types it makes of plain water. The gases, the iodine and the radon of the others do not lie on the ground as yunohana. */
    public Component dissolved() {
        return this == SULFUR ? SpringType.SULFUR.displayName() : this == SILICA ? SpringType.SIMPLE.displayName() : list(types);
    }

    private static Component list(Set<SpringType> types) {
        var names = Component.empty();
        for (var type : types) {
            if (!names.getSiblings().isEmpty()) {
                names.append(Component.translatable("japanese_hot_springs.bath.label.separator"));
            }
            names.append(type.displayName());
        }
        return names;
    }
}
