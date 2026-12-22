package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.PlanetExplosionScript;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.events.sd.SDResolution;
import com.fs.starfarer.api.util.Misc;

/**
 * Playtest sequence: decivilize Killa, run vanilla {@link PlanetExplosionScript} on Hanan Pacha,
 * restore vanilla irradiated Hanan and show a short outcome dialog.
 */
public class SAWHananPachaOutcomeScript implements EveryFrameScript {

	protected PlanetAPI hanan;
	protected PlanetExplosionScript explosion;
	protected boolean started;
	protected boolean killaApplied;
	protected boolean hananRestored;
	protected boolean skipExplosion;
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
			killaApplied = true;
			MarketAPI colony = Global.getSector().getEconomy().getMarket(SAWYmaWarEffects.ENTITY_HANAN);
			if (colony == null) {
				colony = hanan.getMarket();
			}
			if (colony != null && !colony.isPlanetConditionMarketOnly()) {
				hanan.addTag(Tags.PLANET_NO_COLONIZATION);
				SDResolution.cleanUpFleetsAffectedByPlanetOrFactionDestruction();
				explosion = new PlanetExplosionScript(hanan);
			} else {
				skipExplosion = true;
				SAWYmaWarEffects.applyVanillaHananPachaState(hanan);
				hananRestored = true;
			}
			return;
		}

		if (!skipExplosion && explosion != null && !explosion.isDone()) {
			return;
		}

		if (!hananRestored) {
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