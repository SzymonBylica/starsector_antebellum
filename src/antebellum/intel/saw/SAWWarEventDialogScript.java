package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Opens a short global rule dialog for the Second AI War start or ending.
 * Waits until no other campaign dialog is showing.
 */
public class SAWWarEventDialogScript implements EveryFrameScript {

	public static final String MEM_START_DONE = "$ante_saw_startDialog_done";
	public static final String MEM_END_DONE = "$ante_saw_endDialog_done";
	public static final String START_RULE = "ante_sawWarStarted";
	public static final String END_RULE = "ante_sawWarEnded";
	/** Vanilla Sindrian Diktat hostile market music. File: faction_diktat_market_02_hostile.ogg */
	public static final String START_MUSIC = "music_diktat_market_hostile";
	public static final String START_MUSIC_FILE = "faction_diktat_market_02_hostile";

	protected final String ruleId;
	protected final String doneFlag;
	protected final String logLabel;
	protected float dialogDelayDays = 0.2f;
	protected Boolean dialogDone;
	protected boolean dialogShown;
	protected boolean musicHeld;
	/** Real seconds to wait after playCustomMusic before another restart. Fade is 1s and playback starts on the sound thread. */
	protected float musicReplayWait;

	public SAWWarEventDialogScript(String ruleId, String doneFlag, String logLabel) {
		this.ruleId = ruleId;
		this.doneFlag = doneFlag;
		this.logLabel = logLabel;
	}

	public static void showStart() {
		ensure(START_RULE, MEM_START_DONE, "war start");
	}

	public static void showEnd() {
		ensure(END_RULE, MEM_END_DONE, "war ending");
	}

	public static void ensurePending() {
		if (SecondAIWar.isActive() && !alreadyShown(MEM_START_DONE)) showStart();
		if (SecondAIWar.hasEnded() && !alreadyShown(MEM_END_DONE)) showEnd();
	}

	protected static void ensure(String ruleId, String doneFlag, String logLabel) {
		if (alreadyShown(doneFlag)) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWWarEventDialogScript && !script.isDone()
					&& ruleId.equals(((SAWWarEventDialogScript) script).ruleId)) {
				return;
			}
		}
		Global.getSector().addScript(new SAWWarEventDialogScript(ruleId, doneFlag, logLabel));
	}

	protected static boolean alreadyShown(String doneFlag) {
		return Global.getSector().getMemoryWithoutUpdate().getBoolean(doneFlag);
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

		if (dialogShown) {
			CampaignUIAPI openUi = Global.getSector().getCampaignUI();
			if (openUi != null && openUi.isShowingDialog()) {
				if (musicReplayWait > 0f) musicReplayWait -= amount;
				holdStartMusic();
				return;
			}
			releaseStartMusic();
			dialogDone = true;
			return;
		}

		if (alreadyShown(doneFlag)) {
			dialogDone = true;
			return;
		}

		float days = Global.getSector().getClock().convertToDays(amount);
		dialogDelayDays -= days;
		if (dialogDelayDays > 0f) return;

		CampaignUIAPI ui = Global.getSector().getCampaignUI();
		if (ui.isShowingDialog()) return;

		boolean shown = Misc.showRuleDialog(Global.getSector().getPlayerFleet(), ruleId);
		if (shown) {
			Global.getSector().getMemoryWithoutUpdate().set(doneFlag, true);
			AntebellumModPlugin.log.info("Antebellum: showed the " + logLabel + " dialog.");
			if (START_RULE.equals(ruleId)) {
				dialogShown = true;
				holdStartMusic();
			} else {
				dialogDone = true;
			}
		} else {
			dialogDelayDays = 0.2f + 0.3f * (float) Math.random();
		}
	}

	/**
	 * The start rule already calls PlayCustomMusic. Opening the interaction dialog
	 * starts default campaign or market music afterward, which replaces that track.
	 * Hold {@link #START_MUSIC} until the dialog closes.
	 * playCustomMusic is asynchronous, so getCurrentMusicId can still report the
	 * previous track for a moment. Restarting every frame exhausts OpenAL sources.
	 */
	protected void holdStartMusic() {
		if (Global.getSoundPlayer() == null) return;
		Global.getSoundPlayer().setSuspendDefaultMusicPlayback(true);
		// getCurrentMusicId returns the file name, not the music-set id.
		String current = Global.getSoundPlayer().getCurrentMusicId();
		boolean startPlaying = current != null
				&& (current.contains(START_MUSIC_FILE) || current.contains(START_MUSIC));
		if (!startPlaying && musicReplayWait <= 0f) {
			Global.getSoundPlayer().playCustomMusic(1, 1, START_MUSIC, true);
			musicReplayWait = 3f;
		}
		if (!musicHeld) {
			AntebellumModPlugin.log.info("Antebellum: war start is playing " + START_MUSIC + ".");
			musicHeld = true;
		}
	}

	protected void releaseStartMusic() {
		if (!musicHeld) return;
		musicHeld = false;
		if (Global.getSoundPlayer() != null) {
			Global.getSoundPlayer().setSuspendDefaultMusicPlayback(false);
			Global.getSoundPlayer().restartCurrentMusic();
		}
	}
}
