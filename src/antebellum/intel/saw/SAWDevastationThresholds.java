package antebellum.intel.saw;

/**
 * Devastation point thresholds for war-driven map changes.
 * Interest-point order is a template for playtesting; later passes can move the constants.
 */
public class SAWDevastationThresholds {

	/**
	 * Epiphany taken by the Pathers.
	 * Same kind of war threshold as the later pirate takeovers: crossing this value
	 * changes who owns the world. Epiphany becomes a Luddic Path planet, not a free port.
	 */
	public static final int EPIPHANY_PATHERS = 50;

	/**
	 * Garnir becomes pirate owned.
	 * The existing playtest flip still applies at this value.
	 */
	public static final int GARNIR_PIRATES = 100;

	/** Donn becomes pirate owned. */
	public static final int DONN_PIRATES = 150;

	/**
	 * Hanan Pacha and Killa destroyed.
	 * The existing playtest planet-killer and decivilization still apply at this value.
	 */
	public static final int HANAN_PACHA_AND_KILLA = 200;

	/**
	 * Qaras unrest. Applies the recent-unrest icon and a -4 stability penalty.
	 * Does not change who owns Qaras.
	 */
	public static final int QARAS_UNREST = 250;

	/**
	 * War drags on; Artemisia Sun steps down.
	 * Shows a placeholder outcome dialog. Does not remove Sun or change faction leadership.
	 */
	public static final int SUN_STEPS_DOWN = 300;

	/**
	 * Kanni becomes pirate owned.
	 * The interest-point name is still the earlier mercenary mark.
	 */
	public static final int KANNI_MERCENARIES = 350;

	/**
	 * Roughly where vanilla history is supposed to end in a white peace.
	 * A note only; the bar does not add a full event here.
	 */
	public static final int VANILLA_WHITE_PEACE_NOTE = 370;

	/** Derinkuyu Mining Station unrest and rebellion. Presentation only in this pass. */
	public static final int DERINKUYU_REBELLION = 400;

	/**
	 * Port Tse taken over by mercenaries.
	 * Port Tse becomes a pirate free port, using the same flip as Garnir, Donn, and Kanni.
	 */
	public static final int PORT_TSE_MERCENARIES = 450;

	/** Kanta invades Tibicena. Launches the existing pirate invasion mission. */
	public static final int KANTA_TIBICENA = 500;

	/**
	 * Late-war bombardment marker. Presentation only.
	 * Strategic bombing of Nachiketa launches from the victory bar at 350, not from this mark.
	 */
	public static final int NACHIKETA_BOMBING = 550;

	/**
	 * War-end marker. Reaching 600 ends the war.
	 * Strategic bombing of Eochu Bres launches from the victory bar at 150, not from this mark.
	 */
	public static final int EOCHU_BRES_ATTACKED = 600;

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
