package marketlab.service;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Amounts are stored and calculated in cents and only turned into text here. */
public final class Money {

    private Money() {
    }

    /** For example 1,299.90 TRY. */
    public static String format(long cents) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT))
                .format(BigDecimal.valueOf(cents, 2)) + " TRY";
    }
}
