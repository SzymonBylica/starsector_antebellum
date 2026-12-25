package antebellum;

public class AnteIds {
	public static final String MOD_ID = "starsector_antebellum";

	public static final String CHARTERY = "chartery_of_opis";

	/** Sector-setup cycle used by the existing Antebellum map. The live start does not leave the clock here. */
	public static final int START_CYCLE = 178;

	/**
	 * Visible campaign date for the live start: March, cycle 189.
	 * CampaignClock.set passes the month straight to GregorianCalendar, whose months are 0-based,
	 * so calendar month 2 is March. CampaignClock.getMonth is 1-based, so March reads as 3.
	 */
	public static final int LIVE_START_CYCLE = 189;
	public static final int LIVE_START_CALENDAR_MONTH = 2;
	public static final int LIVE_START_DAY = 1;

	/** The Second AI War starts on its own at the beginning of March, cycle 189. Debug can start it earlier. */
	public static final int WAR_AUTO_START_CYCLE = 189;
	public static final int WAR_AUTO_START_MONTH = 3;

	public static final String SETTING_DEBUG_MENU = "antebellum_debugMenu";

	/** Global memory flag set on new games created with this mod, so later code can tell c178 saves apart. */
	public static final String MEM_C178_START = "$ante_c178Start";

	/** Set when the live new-game start is chosen, so that start's date and Askonia setup run once the campaign exists. */
	public static final String MEM_START_SAW_189 = "$ante_sawStart189";
}
