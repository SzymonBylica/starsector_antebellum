package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Devastation 300: a global outcome dialog that Artemisia Sun is stepping down.
 * Placeholder text only. Sun stays in place and faction leadership is unchanged.
 */
public class SAWSunStepsDownScript implements EveryFrameScript {

	public static final String MEM_DONE = "$ante_saw_sunStepsDown_done";
	public static final String RULE_ID = "ante_sawSunStepsDown";

	protected float dialogDelayDays = 0.2f;
	protected Boolean dialogDone;

	public static void applyFromThreshold() {
		if (alreadyShown()) return;
		ensure();
	}

	public static void ensure() {
		if (alreadyShown()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWSunStepsDownScript && !script.isDone()) return;
		}
		Global.getSector().addScript(new SAWSunStepsDownScript());
	}

	public static boolean alreadyShown() {
		return Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_DONE);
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
		if (alreadyShown()) {
			dialogDone = true;
			return;
		}
		if (!SecondAIWar.isActive()) {
			dialogDone = true;
			return;
		}

		float days = Global.getSector().getClock().convertToDays(amount);
		dialogDelayDays -= days;
		if (dialogDelayDays > 0f) return;

		CampaignUIAPI ui = Global.getSector().getCampaignUI();
		if (ui.isShowingDialog()) return;

		boolean shown = Misc.showRuleDialog(Global.getSector().getPlayerFleet(), RULE_ID);
		if (shown) {
			Global.getSector().getMemoryWithoutUpdate().set(MEM_DONE, true);
			dialogDone = true;
			SAWWarEventSound.play();
			AntebellumModPlugin.log.info("Antebellum: showed the devastation 300 Sun placeholder dialog.");
		} else {
			dialogDelayDays = 0.2f + 0.3f * (float) Math.random();
		}
	}
}
