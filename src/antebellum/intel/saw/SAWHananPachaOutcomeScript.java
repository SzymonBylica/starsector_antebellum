package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * At devastation 200 a battle starts at Hanan Pacha, even if that world already has one.
 * Sixteen days later the destruction bombardment runs for 10 days, using the same glow as an invasion.
 * Five days into that animation, Hanan Pacha and Killa switch to the vanilla ruined state.
 * Killa gets the same bombardment glow from one day before that switch, for two days.
 * The battle stays open and keeps fighting through the Hanan animation.
 */
public class SAWHananPachaOutcomeScript implements EveryFrameScript {

	public static final String MEM_START = "$ante_saw_hananSequenceStart";
	public static final float BATTLE_WAIT_DAYS = 16f;
	public static final float BOMBARD_DAYS = 10f;
	public static final float SWITCH_AFTER_BOMBARD_DAYS = 5f;
	public static final float KILLA_ANIM_BEFORE_SWITCH_DAYS = 1f;
	public static final float KILLA_ANIM_DAYS = 2f;

	protected PlanetAPI hanan;
	protected boolean started;
	protected boolean battleSpawned;
	protected boolean switched;
	protected float dialogDelayDays = 1f;
	protected Boolean dialogDone;

	public SAWHananPachaOutcomeScript(PlanetAPI hanan) {
		this.hanan = hanan;
	}

	@Override
	public boolean isDone() {
		return dialogDone != null && dialogDone;
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (isDone()) return;
		if (hanan == null) {
			dialogDone = true;
			return;
		}

		if (!started) {
			started = true;
			if (startTimestamp() == null) {
				Global.getSector().getMemoryWithoutUpdate().set(MEM_START,
						Long.valueOf(Global.getSector().getClock().getTimestamp()));
			}
			spawnBattle();
			AntebellumModPlugin.log.info("Antebellum: Hanan Pacha battle started. Destruction begins in "
					+ (int) BATTLE_WAIT_DAYS + " days.");
			return;
		}

		if (!battleSpawned) spawnBattle();

		float sinceStart = daysSinceStart();
		if (sinceStart < BATTLE_WAIT_DAYS) return;

		float bombardDays = sinceStart - BATTLE_WAIT_DAYS;
		if (bombardDays < BOMBARD_DAYS) {
			keepBombardmentVisual(hanan, intensityFor(bombardDays));
		}
		keepKillaVisual(bombardDays);

		if (!switched && bombardDays >= SWITCH_AFTER_BOMBARD_DAYS) {
			SAWYmaWarEffects.removeHananColonyIfPresent();
			SAWYmaWarEffects.applyVanillaHananPachaState(hanan);
			SAWYmaWarEffects.applyVanillaKillaState();
			switched = true;
			AntebellumModPlugin.log.info("Antebellum: Hanan Pacha and Killa switched to the ruined state.");
		}

		if (bombardDays < BOMBARD_DAYS) return;

		if (!switched) {
			SAWYmaWarEffects.removeHananColonyIfPresent();
			SAWYmaWarEffects.applyVanillaHananPachaState(hanan);
			SAWYmaWarEffects.applyVanillaKillaState();
			switched = true;
		}

		float days = Global.getSector().getClock().convertToDays(amount);
		dialogDelayDays -= days;
		if (dialogDelayDays > 0f) return;

		CampaignUIAPI ui = Global.getSector().getCampaignUI();
		if (ui.isShowingDialog()) return;

		boolean shown = Misc.showRuleDialog(Global.getSector().getPlayerFleet(), "ante_sawHananPKOutcome");
		if (shown) {
			Global.getSector().getMemoryWithoutUpdate().set(SAWYmaWarEffects.MEM_HANAN_PK_DONE, true);
			dialogDone = true;
		} else {
			dialogDelayDays = 0.2f + 0.3f * (float) Math.random();
		}
	}

	protected void spawnBattle() {
		if (battleSpawned) return;
		battleSpawned = true;
		float hold = BATTLE_WAIT_DAYS + BOMBARD_DAYS - daysSinceStart();
		if (hold < BOMBARD_DAYS) hold = BOMBARD_DAYS;
		SAWBattleMission mission = SAWBattleMission.spawnDespiteExisting(
				SAWBattleMission.PLACE_HANAN_PACHA, hold);
		if (mission == null) {
			AntebellumModPlugin.log.warn("Antebellum: Hanan Pacha destruction battle did not spawn.");
		}
	}

	protected float daysSinceStart() {
		Long start = startTimestamp();
		if (start == null) return 0f;
		return Global.getSector().getClock().getElapsedDaysSince(start.longValue());
	}

	protected Long startTimestamp() {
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

	/**
	 * Animation days 1-3 normal, day 4 twice, days 5-7 five times, day 8 twice, days 9-10 normal.
	 */
	protected int intensityFor(float bombardDays) {
		if (bombardDays < 3f) return 1;
		if (bombardDays < 4f) return 2;
		if (bombardDays < 7f) return 5;
		if (bombardDays < 8f) return 2;
		return 1;
	}

	protected void keepKillaVisual(float bombardDays) {
		float start = SWITCH_AFTER_BOMBARD_DAYS - KILLA_ANIM_BEFORE_SWITCH_DAYS;
		if (bombardDays < start || bombardDays >= start + KILLA_ANIM_DAYS) return;
		SectorEntityToken killa = Global.getSector().getEntityById(SAWYmaWarEffects.MARKET_KILLA);
		keepBombardmentVisual(killa, 1);
	}

	/** Same glow the invasion plays, stacked and restarted so the requested number stay active. */
	protected void keepBombardmentVisual(SectorEntityToken planet, int copies) {
		if (planet == null || copies <= 0) return;
		int running = bombardmentVisualCount(planet);
		while (running < copies) {
			MarketCMD.addBombardVisual(planet);
			running++;
			if (!planet.isInCurrentLocation()) return;
		}
	}

	protected int bombardmentVisualCount(SectorEntityToken planet) {
		if (planet == null || planet.getScripts() == null) return 0;
		int count = 0;
		for (EveryFrameScript script : planet.getScripts()) {
			if (script instanceof MarketCMD.BombardmentAnimation && !script.isDone()) count++;
		}
		return count;
	}
}
