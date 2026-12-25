package antebellum.intel.saw;

/**
 * Devastation point thresholds for war-driven map changes.
 * Interest-point order is a template for playtesting; later passes can move the constants.
 */
public class SAWDevastationThresholds {

	/** Epiphany taken by the Pathers. Presentation only in this pass. */
	public static final int EPIPHANY_PATHERS = 50;

	/**
	 * Garnir becomes pirate owned.
	 * The existing playtest flip still applies at this value.
	 */
	public static final int GARNIR_PIRATES = 100;

	/** Donn goes to the pirates. Presentation only in this pass. */
	public static final int DONN_PIRATES = 125;

	/**
	 * Hanan Pacha and Killa destroyed.
	 * The existing playtest planet-killer and decivilization still apply at this value.
	 */
	public static final int HANAN_PACHA_AND_KILLA = 200;

	/** War drags on; Artemisia Sun steps down. Presentation only in this pass. */
	public static final int SUN_STEPS_DOWN = 300;

	/**
	 * Playtest alias: flip Garnir to a pirate market when devastation reaches this value.
	 */
	public static final int PLAYTEST_GARNIR_PIRATE_FLIP = GARNIR_PIRATES;

	/**
	 * Playtest alias: planet-killer on Hanan Pacha and decivilize Killa.
	 */
	public static final int PLAYTEST_HANAN_PACHA_PLANETKILLER = HANAN_PACHA_AND_KILLA;

	private SAWDevastationThresholds() {
	}
}
