package antebellum;

public class AnteIds {
	public static final String MOD_ID = "starsector_antebellum";

	public static final String CHARTERY = "chartery_of_opis";

	/** Cycle of the coming-soon Antebellum start. The live start does not leave the clock here. */
	public static final int START_CYCLE = 179;

	/**
	 * Date AnteStart179 would set if that coming-soon start were enabled: January 1, cycle 179.
	 * CampaignClock.set passes the month straight to GregorianCalendar, whose months are 0-based,
	 * so calendar month 0 is January. CampaignClock.getMonth is 1-based, so January reads as 1.
	 * Unused while Cycle 179 stays coming soon.
	 */
	public static final int ANTEBELLUM_START_CYCLE = 179;
	public static final int ANTEBELLUM_START_CALENDAR_MONTH = 0;
	public static final int ANTEBELLUM_START_DAY = 1;

	/**
	 * Visible campaign date for the live start: February 1, cycle 188 (2.188).
	 * CampaignClock.set passes the month straight to GregorianCalendar, whose months are 0-based,
	 * so calendar month 1 is February. CampaignClock.getMonth is 1-based, so February reads as 2.
	 */
	public static final int LIVE_START_CYCLE = 188;
	public static final int LIVE_START_CALENDAR_MONTH = 1;
	public static final int LIVE_START_DAY = 1;

	/** The Second AI War starts on its own at the beginning of March, cycle 189. Debug can start it earlier. */
	public static final int WAR_AUTO_START_CYCLE = 189;
	public static final int WAR_AUTO_START_MONTH = 3;

	public static final String SETTING_DEBUG_MENU = "antebellum_debugMenu";

	/**
	 * Global memory flag set on new games created with this mod, so later code can tell Antebellum saves apart.
	 * The key stays {@code $ante_c178Start} so existing saves still match.
	 */
	public static final String MEM_C178_START = "$ante_c178Start";

	/** Set when the live February 188 start is chosen, so that start's date and Askonia setup run once the campaign exists. */
	public static final String MEM_START_SAW_188 = "$ante_sawStart188";

	/** Set when the debug save-fleet occupation is chosen. */
	public static final String MEM_DEBUG_SAVE_FLEET = "$ante_debugSaveFleet";

	/** Set after the debug save fleet has replaced the starting ships, crew, and cargo, and granted level 10. */
	public static final String MEM_DEBUG_SAVE_FLEET_APPLIED = "$ante_debugSaveFleetApplied";
}
