package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Temporary ceasefire during the Second AI War. The crisis stays active.
 * New combat missions pause. Supply fleets and other peaceful missions continue.
 * After {@link #DURATION_DAYS} days the war resets: hostilities resume and combat
 * missions can spawn again.
 */
public class SAWCeasefire {

	public static final String MEM_FLAG = "$ante_saw_ceasefire";
	public static final String MEM_START = "$ante_saw_ceasefireStart";
	/** Set when the Hanan Pacha outcome dialog is shown and the player has not yet closed it. */
	public static final String MEM_HANAN_PENDING = "$ante_saw_hananCeasefirePending";
	public static final float DURATION_DAYS = 7f;
	public static final String BLOCK_MESSAGE =
			"A temporary ceasefire is in effect. New combat missions are paused.";

	private SAWCeasefire() {
	}

	public static boolean isActive() {
		if (Global.getSector() == null) return false;
		return Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_FLAG);
	}

	public static boolean blocksCombatSpawns() {
		return SecondAIWar.isActive() && isActive();
	}

	/** Short ceasefire line for the Second AI War intel screen. */
	public static String warScreenStatus() {
		if (isActive()) return "Temporary ceasefire: active.";
		return "Temporary ceasefire: inactive.";
	}

	public static String describe() {
		if (!SecondAIWar.isActive()) {
			return "The Second AI War event is not running. Ceasefire flag: "
					+ flagText() + ".";
		}
		if (!isActive()) {
			return "Ceasefire flag: off. The Second AI War is running without a ceasefire.";
		}
		float left = daysRemaining();
		return "Ceasefire flag: on. About " + formatDays(left)
				+ " remain before the war resets. Combat missions stay paused until then.";
	}

	/**
	 * Signs the ceasefire if the war is running and the flag is not already set.
	 * Does not end the crisis or set the war-ended flag.
	 */
	public static boolean start() {
		if (!SecondAIWar.isActive()) return false;
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		mem.unset(MEM_HANAN_PENDING);
		if (isActive()) {
			ensureScript();
			return true;
		}
		mem.set(MEM_FLAG, true);
		mem.set(MEM_START, Long.valueOf(Global.getSector().getClock().getTimestamp()));
		SAWWarRelations.applyCeasefireRelations();
		ensureScript();
		postSignedNotice();
		AntebellumModPlugin.log.info("Antebellum: temporary ceasefire signed. Combat missions pause for "
				+ (int) DURATION_DAYS + " days.");
		return true;
	}

	/** Called when the player closes the Hanan Pacha destruction window. */
	public static void signFromHananClose() {
		if (!SecondAIWar.isActive()) {
			clearPending();
			return;
		}
		start();
	}

	public static void markHananDialogShown() {
		if (Global.getSector() == null) return;
		Global.getSector().getMemoryWithoutUpdate().set(MEM_HANAN_PENDING, true);
	}

	public static void clearPending() {
		if (Global.getSector() == null) return;
		Global.getSector().getMemoryWithoutUpdate().unset(MEM_HANAN_PENDING);
	}

	/**
	 * Save and load keep the flag and the start time. Recreate the timer script if needed.
	 * A dialog that was shown and then lost on load signs the ceasefire, because the
	 * close option cannot fire after the dialog is gone.
	 */
	public static void ensureForActiveWar() {
		if (!SecondAIWar.isActive()) return;
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		if (mem.getBoolean(MEM_HANAN_PENDING) && !isActive()) {
			start();
			return;
		}
		if (mem.getBoolean(MEM_HANAN_PENDING)) {
			mem.unset(MEM_HANAN_PENDING);
		}
		if (!isActive()) return;
		if (startTimestamp() == null) {
			mem.set(MEM_START, Long.valueOf(Global.getSector().getClock().getTimestamp()));
		}
		if (daysElapsed() >= DURATION_DAYS) {
			resetWar();
			return;
		}
		SAWWarRelations.applyCeasefireRelations();
		ensureScript();
	}

	public static void clear() {
		if (Global.getSector() == null) return;
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		mem.unset(MEM_FLAG);
		mem.unset(MEM_START);
		mem.unset(MEM_HANAN_PENDING);
		Global.getSector().removeScriptsOfClass(SAWCeasefireScript.class);
	}

	public static void resetWar() {
		if (!isActive()) {
			clear();
			return;
		}
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		mem.unset(MEM_FLAG);
		mem.unset(MEM_START);
		mem.unset(MEM_HANAN_PENDING);
		Global.getSector().removeScriptsOfClass(SAWCeasefireScript.class);
		if (SecondAIWar.isActive()) {
			SAWWarRelations.restoreWartimeHostilities();
			postResetNotice();
			SAWDevastationIntel devastation = SAWDevastationIntel.get();
			if (devastation != null) {
				SAWMapEffects.ensureKantaTibicenaInvasion(devastation.getProgress());
			}
			SAWBalanceIntel balance = SAWBalanceIntel.get();
			if (balance != null) {
				SAWStrategicBombing.ensureFromBalance(balance.getProgress());
				SAWSlightWinInvasion.ensureFromBalance(balance.getProgress());
			}
			AntebellumModPlugin.log.info("Antebellum: temporary ceasefire ended. Wartime hostilities restored.");
		}
	}

	public static float daysElapsed() {
		Long start = startTimestamp();
		if (start == null) return 0f;
		return Global.getSector().getClock().getElapsedDaysSince(start.longValue());
	}

	public static float daysRemaining() {
		float left = DURATION_DAYS - daysElapsed();
		return left < 0f ? 0f : left;
	}

	protected static void ensureScript() {
		if (!SecondAIWar.isActive() || !isActive()) return;
		if (Global.getSector().hasScript(SAWCeasefireScript.class)) return;
		Global.getSector().addScript(new SAWCeasefireScript());
	}

	protected static void postSignedNotice() {
		MessageIntel intel = new MessageIntel(
				"The Hegemony and Tri-Tachyon have signed a temporary ceasefire. Combat missions pause. The Second AI War crisis continues.",
				Misc.getHighlightColor());
		intel.setIcon(Global.getSettings().getSpriteName("events", "ante_saw_balance"));
		intel.setSound(SAWWarEventSound.id());
		Global.getSector().getIntelManager().addIntel(intel);
	}

	protected static void postResetNotice() {
		SAWCeasefireResetIntel intel = new SAWCeasefireResetIntel();
		intel.setImportant(Boolean.TRUE);
		Global.getSector().getIntelManager().addIntel(intel);
	}

	protected static String flagText() {
		return isActive() ? "on" : "off";
	}

	protected static String formatDays(float days) {
		int whole = (int) Math.ceil(days);
		if (whole <= 0) return "0 days";
		if (whole == 1) return "1 day";
		return whole + " days";
	}

	protected static Long startTimestamp() {
		Object raw = Global.getSector().getMemoryWithoutUpdate().get(MEM_START);
		if (raw instanceof Long) return (Long) raw;
		if (raw instanceof Number) return Long.valueOf(((Number) raw).longValue());
		if (raw instanceof String) {
			try {
				return Long.valueOf((String) raw);
			} catch (NumberFormatException ignored) {
				return null;
			}
		}
		return null;
	}

	public static class SAWCeasefireScript implements EveryFrameScript {

		@Override
		public boolean isDone() {
			return !SecondAIWar.isActive() || !SAWCeasefire.isActive();
		}

		@Override
		public boolean runWhilePaused() {
			return false;
		}

		@Override
		public void advance(float amount) {
			if (isDone()) return;
			if (SAWCeasefire.daysElapsed() >= DURATION_DAYS) {
				SAWCeasefire.resetWar();
			}
		}
	}

	/**
	 * Important intel notice when the temporary ceasefire ends.
	 * Uses the colony-threat sound, the same prominence as a colony-crisis raid notice.
	 */
	public static class SAWCeasefireResetIntel extends BaseIntelPlugin {

		@Override
		protected String getName() {
			return "Second AI War ceasefire ended";
		}

		@Override
		public String getIcon() {
			return Global.getSettings().getSpriteName("events", "ante_saw_balance");
		}

		@Override
		public String getCommMessageSound() {
			return SAWWarEventSound.id();
		}

		@Override
		public String getSortString() {
			return "Second AI War";
		}

		@Override
		public void createSmallDescription(com.fs.starfarer.api.ui.TooltipMakerAPI info, float width, float height) {
			info.addPara(
					"The temporary ceasefire after the destruction of Hanan Pacha has ended. "
							+ "The Hegemony and Tri-Tachyon are hostile again, and combat missions can spawn. "
							+ "The Second AI War crisis is still running.",
					Misc.getTextColor(), 0f);
		}
	}
}
