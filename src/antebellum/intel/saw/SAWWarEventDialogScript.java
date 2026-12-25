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

	protected final String ruleId;
	protected final String doneFlag;
	protected final String logLabel;
	protected float dialogDelayDays = 0.2f;
	protected Boolean dialogDone;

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
		return false;
	}

	@Override
	public void advance(float amount) {
		if (isDone()) return;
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
			dialogDone = true;
			AntebellumModPlugin.log.info("Antebellum: showed the " + logLabel + " dialog.");
		} else {
			dialogDelayDays = 0.2f + 0.3f * (float) Math.random();
		}
	}
}
