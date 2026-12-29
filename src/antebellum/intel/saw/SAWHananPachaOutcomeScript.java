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
 * At devastation 200 a battle is sent to Hanan Pacha, even if that world already has one.
 * The destruction sequence starts when that battle actually starts: both lead fleets are
 * at Hanan Pacha and their orders have changed to engage. The destruction bombardment
 * then runs at once for 10 days, using the same glow as an invasion.
 * Six days into that animation, Hanan Pacha switches to the vanilla ruined state.
 * Killa switches two days into the bombardment.
 * Killa gets the same bombardment glow from one day before that switch, for two days.
 * The battle stays open and keeps fighting through the Hanan animation.
 * If the battle never forms, a failsafe starts the same sequence 25 days after devastation 200.
 */
public class SAWHananPachaOutcomeScript implements EveryFrameScript {

	public static final String MEM_START = "$ante_saw_hananSequenceStart";
	/** Set when devastation 200 sends the battle and the sequence is still waiting to start. */
	public static final String MEM_WAIT = "$ante_saw_hananBattleWaitStart";
	/** Days after devastation 200 before the sequence starts if the fight never forms. */
	public static final float FAILSAFE_DAYS = 25f;
	public static final float BOMBARD_DAYS = 10f;
	public static final float SWITCH_AFTER_BOMBARD_DAYS = 6f;
	public static final float KILLA_SWITCH_AFTER_BOMBARD_DAYS = 2f;
	public static final float KILLA_ANIM_BEFORE_SWITCH_DAYS = 1f;
	public static final float KILLA_ANIM_DAYS = 2f;

	protected PlanetAPI hanan;
	protected boolean started;
	protected boolean battleSpawned;
	protected boolean switched;
	protected boolean killaSwitched;
	protected boolean waitingForBattle;
	protected boolean battleCheckStopped;
	protected SAWBattleMission destructionBattle;
	protected float dialogDelayDays = 1f;
	protected Boolean dialogDone;
	protected boolean dialogShown;
	protected boolean musicHeld;
	/** Real seconds to wait after playCustomMusic before another restart. Fade is 1s and playback starts on the sound thread. */
	protected float musicReplayWait;
	public static final String HANAN_MUSIC = "music_encounter_tense";

	public SAWHananPachaOutcomeScript(PlanetAPI hanan) {
		this.hanan = hanan;
	}

	@Override
	public boolean isDone() {
		return dialogDone != null && dialogDone;
	}

	@Override
	public boolean runWhilePaused() {
		return dialogShown;
	}

	@Override
	public void advance(float amount) {
		if (isDone()) return;
		if (hanan == null) {
			releaseHananMusic();
			dialogDone = true;
			return;
		}

		if (dialogShown) {
			CampaignUIAPI openUi = Global.getSector().getCampaignUI();
			if (openUi != null && openUi.isShowingDialog()) {
				if (musicReplayWait > 0f) musicReplayWait -= amount;
				holdHananMusic();
				return;
			}
			releaseHananMusic();
			dialogDone = true;
			return;
		}

		if (!started) {
			if (startTimestamp() != null) {
				beginSequence("saved sequence start");
				return;
			}
			if (!waitingForBattle) {
				if (waitTimestamp() != null) {
					waitingForBattle = true;
				} else {
					beginWait();
					return;
				}
			}
			if (!battleSpawned) spawnBattle();
			if (!battleCheckStopped && destructionBattleEngaged()) {
				beginSequence("battle fleets engaged");
				return;
			}
			if (failsafeDue()) {
				beginSequence("failsafe");
				return;
			}
			return;
		}

		if (!battleSpawned) spawnBattle();

		float bombardDays = daysSinceStart();
		if (bombardDays < BOMBARD_DAYS) {
			keepBombardmentVisual(hanan, intensityFor(bombardDays));
		}
		keepKillaVisual(bombardDays);

		if (!killaSwitched && bombardDays >= KILLA_SWITCH_AFTER_BOMBARD_DAYS) {
			SAWYmaWarEffects.applyVanillaKillaState();
			killaSwitched = true;
			AntebellumModPlugin.log.info("Antebellum: Killa switched to the ruined state in Yma.");
		}

		if (!switched && bombardDays >= SWITCH_AFTER_BOMBARD_DAYS) {
			switchHanan();
		}

		if (bombardDays < BOMBARD_DAYS) return;

		if (!killaSwitched) {
			SAWYmaWarEffects.applyVanillaKillaState();
			killaSwitched = true;
		}
		if (!switched) switchHanan();

		float days = Global.getSector().getClock().convertToDays(amount);
		dialogDelayDays -= days;
		if (dialogDelayDays > 0f) return;

		CampaignUIAPI ui = Global.getSector().getCampaignUI();
		if (ui.isShowingDialog()) return;

		boolean shown = Misc.showRuleDialog(Global.getSector().getPlayerFleet(), "ante_sawHananPKOutcome");
		if (shown) {
			Global.getSector().getMemoryWithoutUpdate().set(SAWYmaWarEffects.MEM_HANAN_PK_DONE, true);
			SAWCeasefire.markHananDialogShown();
			dialogShown = true;
			holdHananMusic();
		} else {
			dialogDelayDays = 0.2f + 0.3f * (float) Math.random();
		}
	}

	/**
	 * The outcome rule already calls PlayCustomMusic. Docked independent-market music
	 * can replace that track, so the script holds {@link #HANAN_MUSIC} until the dialog closes.
	 * playCustomMusic is asynchronous, so getCurrentMusicId can still report the
	 * previous track for a moment. Restarting every frame exhausts OpenAL sources.
	 */
	protected void holdHananMusic() {
		if (Global.getSoundPlayer() == null) return;
		Global.getSoundPlayer().setSuspendDefaultMusicPlayback(true);
		// getCurrentMusicId returns the file name, not the music-set id.
		String current = Global.getSoundPlayer().getCurrentMusicId();
		boolean tensePlaying = current != null
				&& (current.contains("campaign_tense_encounter") || current.contains(HANAN_MUSIC));
		if (!tensePlaying && musicReplayWait <= 0f) {
			Global.getSoundPlayer().playCustomMusic(1, 1, HANAN_MUSIC, true);
			musicReplayWait = 3f;
			if (!musicHeld) {
				AntebellumModPlugin.log.info("Antebellum: Hanan Pacha outcome is playing " + HANAN_MUSIC + ".");
			}
			musicHeld = true;
		} else if (tensePlaying) {
			musicHeld = true;
		}
	}

	protected void releaseHananMusic() {
		if (!musicHeld) return;
		musicHeld = false;
		if (Global.getSoundPlayer() != null) {
			Global.getSoundPlayer().setSuspendDefaultMusicPlayback(false);
			Global.getSoundPlayer().restartCurrentMusic();
		}
	}

	/** Called by the destruction battle when both lead fleets change orders to engage. */
	public void startFromBattle() {
		if (started || isDone()) return;
		beginSequence("battle fleets engaged");
	}

	protected void beginWait() {
		waitingForBattle = true;
		if (waitTimestamp() == null) {
			Global.getSector().getMemoryWithoutUpdate().set(MEM_WAIT,
					Long.valueOf(Global.getSector().getClock().getTimestamp()));
		}
		spawnBattle();
		AntebellumModPlugin.log.info("Antebellum: Hanan Pacha battle sent. Destruction waits until both fleets engage, "
				+ "or until the " + (int) FAILSAFE_DAYS + "-day failsafe.");
	}

	protected void beginSequence(String reason) {
		if (started) return;
		started = true;
		waitingForBattle = false;
		battleCheckStopped = true;
		if (startTimestamp() == null) {
			Global.getSector().getMemoryWithoutUpdate().set(MEM_START,
					Long.valueOf(Global.getSector().getClock().getTimestamp()));
		}
		Global.getSector().getMemoryWithoutUpdate().unset(MEM_WAIT);
		if (!battleSpawned) spawnBattle();
		holdBattleThroughSequence();
		AntebellumModPlugin.log.info("Antebellum: Hanan Pacha destruction sequence started (" + reason
				+ "). Bombardment begins now.");
	}

	protected void spawnBattle() {
		if (battleSpawned) return;
		battleSpawned = true;
		float hold = started
				? BOMBARD_DAYS - daysSinceStart()
				: FAILSAFE_DAYS + BOMBARD_DAYS;
		if (hold < BOMBARD_DAYS) hold = BOMBARD_DAYS;
		SAWBattleMission mission = SAWBattleMission.spawnDespiteExisting(
				SAWBattleMission.PLACE_HANAN_PACHA, hold);
		if (mission == null) {
			battleSpawned = false;
			AntebellumModPlugin.log.warn("Antebellum: Hanan Pacha destruction battle did not spawn in Yma.");
			return;
		}
		mission.markHananDestruction();
		destructionBattle = mission;
	}

	protected void holdBattleThroughSequence() {
		SAWBattleMission mission = destructionBattle();
		if (mission == null) return;
		float hold = BOMBARD_DAYS - daysSinceStart();
		if (hold < BOMBARD_DAYS) hold = BOMBARD_DAYS;
		mission.holdFightingFor(hold);
	}

	/**
	 * While waiting, look only at the two lead fleets of this destruction battle.
	 * Does not scan the sector.
	 */
	protected boolean destructionBattleEngaged() {
		SAWBattleMission mission = destructionBattle();
		return mission != null && mission.destructionFightStarted();
	}

	protected SAWBattleMission destructionBattle() {
		if (destructionBattle != null && !destructionBattle.isDone()) return destructionBattle;
		destructionBattle = SAWBattleMission.findHananDestructionBattle();
		return destructionBattle;
	}

	protected boolean failsafeDue() {
		Long wait = waitTimestamp();
		if (wait == null) return false;
		return Global.getSector().getClock().getElapsedDaysSince(wait.longValue()) >= FAILSAFE_DAYS;
	}

	protected float daysSinceStart() {
		Long start = startTimestamp();
		if (start == null) return 0f;
		return Global.getSector().getClock().getElapsedDaysSince(start.longValue());
	}

	protected Long waitTimestamp() {
		return timestamp(MEM_WAIT);
	}

	protected Long startTimestamp() {
		return timestamp(MEM_START);
	}

	protected Long timestamp(String key) {
		Object raw = Global.getSector().getMemoryWithoutUpdate().get(key);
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

	protected void switchHanan() {
		SAWYmaWarEffects.removeHananColonyIfPresent();
		SAWYmaWarEffects.applyVanillaHananPachaState(hanan);
		switched = true;
		SAWYmaWarEffects.postHananDecivilizedMessage();
		AntebellumModPlugin.log.info("Antebellum: Hanan Pacha switched to the ruined state in Yma.");
	}

	/**
	 * Animation days 1-2 normal, day 3 twice, day 4 four times, day 5 ten times,
	 * day 6 twenty times, day 7 ten times, day 8 four times, days 9-10 normal.
	 * The first two days and the last two days keep the old intensity. The middle
	 * days are twice the previous curve (1 1 1 2 5 10 5 2 1 1).
	 */
	protected int intensityFor(float bombardDays) {
		if (bombardDays < 2f) return 1;
		if (bombardDays < 3f) return 2;
		if (bombardDays < 4f) return 4;
		if (bombardDays < 5f) return 10;
		if (bombardDays < 6f) return 20;
		if (bombardDays < 7f) return 10;
		if (bombardDays < 8f) return 4;
		return 1;
	}

	protected void keepKillaVisual(float bombardDays) {
		float start = KILLA_SWITCH_AFTER_BOMBARD_DAYS - KILLA_ANIM_BEFORE_SWITCH_DAYS;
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
