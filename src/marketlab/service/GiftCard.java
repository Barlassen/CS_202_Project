package marketlab.service;

/** A gift card that the customer bought. Anyone who has the code can use it. */
public record GiftCard(int id, String code, int initialCents, int balanceCents) {

    public int usedCents() {
        return initialCents - balanceCents;
    }
}
