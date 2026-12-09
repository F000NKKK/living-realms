package io.github.f000nkkk.livingrealms.core.settlement;

import static java.util.Objects.requireNonNull;

/** Bounded display metadata. Empty strings denote unset names, never a user-supplied name. */
public record SettlementNames(String settlement, String polity) {

    public static final int MAX_LENGTH = 48;
    public static final SettlementNames EMPTY = new SettlementNames("", "");

    public SettlementNames {
        requireNonNull(settlement);
        requireNonNull(polity);
    }

    public static boolean validName(String value) {
        return value != null && !value.isBlank() && value.length() <= MAX_LENGTH
                && value.equals(value.strip())
                && value.codePoints().noneMatch(code -> Character.isISOControl(code)
                        || Character.getType(code) == Character.FORMAT
                        || Character.getType(code) == Character.SURROGATE
                        || Character.getType(code) == Character.LINE_SEPARATOR
                        || Character.getType(code) == Character.PARAGRAPH_SEPARATOR);
    }

    public boolean validStored() {
        return (settlement.isEmpty() || validName(settlement))
                && (polity.isEmpty() || validName(polity));
    }
}
