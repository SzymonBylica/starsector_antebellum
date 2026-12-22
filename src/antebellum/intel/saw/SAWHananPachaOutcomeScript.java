package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;
import com.fs.starfarer.api.util.Misc;

/**
 * Playtest sequence: decivilize Killa, saturation-bombardment visuals on Hanan Pacha
 * (vanilla {@link MarketCMD.BombardmentAnimation}), then vanilla ruined Hanan state and outcome dialog.
 */
public class SAWHananPachaOutcomeScript implements EveryFrameScript {

	protected PlanetAPI hanan;
	protected MarketCMD.BombardmentAnimation bombardment;
	protected boolean started;
	protected boolean hananRestored;
	protected boolean skipBombardment;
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

		if (!started) {
			started = true;
			SAWYmaWarEffects.applyVanillaKillaState();
			MarketAPI colony = Global.getSector().getEconomy().getMarket(SAWYmaWarEffects.ENTITY_HANAN);
			if (colony == null) {
				colony = hanan.getMarket();
			}
			if (colony != null && !colony.isPlanetConditionMarketOnly()) {
				bombardment = SAWYmaWarEffects.startSaturationBombardmentVisual(hanan);
			} else {
				skipBombardment = true;
				SAWYmaWarEffects.applyVanillaHananPachaState(hanan);
				hananRestored = true;
			}
			return;
		}

		if (!skipBombardment && bombardment != null && !bombardment.isDone()) {
			return;
		}

		if (!hananRestored) {
			SAWYmaWarEffects.removeHananColonyIfPresent();
			SAWYmaWarEffects.applyVanillaHananPachaState(hanan);
			hananRestored = true;
		}

		float days = Global.getSector().getClock().convertToDays(amount);
		dialogDelayDays -= days;
		if (dialogDelayDays > 0f) {
			return;
		}

		CampaignUIAPI ui = Global.getSector().getCampaignUI();
		if (ui.isShowingDialog()) {
			return;
		}

		boolean shown = Misc.showRuleDialog(Global.getSector().getPlayerFleet(), "ante_sawHananPKOutcome");
		if (shown) {
			dialogDone = true;
		} else {
			dialogDelayDays = 0.2f + 0.3f * (float) Math.random();
		}
	}
}