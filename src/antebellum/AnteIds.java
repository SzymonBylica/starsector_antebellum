package antebellum;

public class AnteIds {
	public static final String MOD_ID = "starsector_antebellum";

	public static final String CHARTERY = "chartery_of_opis";

	/** Sector-setup cycle used by the existing Antebellum map. The live 189 start does not leave the clock here. */
	public static final int START_CYCLE = 178;

	/** Visible campaign date for the live "189 - second AI war" start. */
	public static final int WAR_START_CYCLE = 189;

	public static final String SETTING_DEBUG_MENU = "antebellum_debugMenu";

	/** Global memory flag set on new games created with this mod, so later code can tell c178 saves apart. */
	public static final String MEM_C178_START = "$ante_c178Start";

	/** Set when the new-game 189 start is chosen, so the Second AI War starts once the campaign exists. */
	public static final String MEM_START_SAW_189 = "$ante_sawStart189";
}
