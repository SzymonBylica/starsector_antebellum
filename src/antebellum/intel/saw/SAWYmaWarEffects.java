package antebellum.intel.saw;

import java.awt.Color;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Planets;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.deciv.DecivTracker;
import com.fs.starfarer.api.impl.campaign.procgen.StarSystemGenerator;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Yma-specific Second AI War outcomes (Hanan Pacha planet-killer, Killa decivilized).
 * End states match vanilla {@code Yma.java} generation for those worlds.
 */
public class SAWYmaWarEffects {

	public static final String MEM_HANAN_PK_DONE = "$ante_saw_hananPachaPk_done";
	public static final String ENTITY_HANAN = "hanan_pacha";
	public static final String MARKET_KILLA = "killa";
	/** Vanilla c206 short/long text; separate ids because Antebellum overrides {@code planet_hanan_pacha} / {@code planet_killa} for the Antebellum map. */
	public static final String DESC_HANAN_RUINED = "planet_hanan_pacha_vanilla_ruined";
	public static final String DESC_KILLA_RUINED = "planet_killa_vanilla_ruined";

	public static void applyPlaytestHananPachaPlanetKiller() {
		beginHananSequence(true);
	}

	/**
	 * A save that already shows the ruined world is left alone.
	 * A save that crossed 200 before the sequence finished gets the script back,
	 * keeping the battle wait or the sequence start time.
	 */
	public static void ensureHananSequence() {
		beginHananSequence(false);
	}

	/** Starts the destruction sequence when the Hanan battle fleets engage. */
	public static void startHananSequenceFromBattle() {
		for (com.fs.starfarer.api.EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWHananPachaOutcomeScript && !script.isDone()) {
				((SAWHananPachaOutcomeScript) script).startFromBattle();
			}
		}
	}

	/**
	 * A fresh crossing of 200 sends the Hanan battle and starts waiting for that fight.
	 * An older start time left in memory would otherwise make the destruction happen at once.
	 */
	protected static void beginHananSequence(boolean fresh) {
		SectorEntityToken hananToken = Global.getSector().getEntityById(ENTITY_HANAN);
		if (!(hananToken instanceof PlanetAPI)) {
			AntebellumModPlugin.log.warn("Antebellum: " + ENTITY_HANAN + " not found for planet-killer event in Yma");
			return;
		}
		PlanetAPI hanan = (PlanetAPI) hananToken;
		if (alreadyRuined(hanan)) {
			Global.getSector().getMemoryWithoutUpdate().set(MEM_HANAN_PK_DONE, true);
			return;
		}
		if (fresh) {
			stopHananSequence();
			Global.getSector().getMemoryWithoutUpdate().unset(SAWHananPachaOutcomeScript.MEM_START);
			Global.getSector().getMemoryWithoutUpdate().unset(SAWHananPachaOutcomeScript.MEM_WAIT);
			Global.getSector().getMemoryWithoutUpdate().unset(MEM_HANAN_PK_DONE);
		} else if (sequenceRunning()) {
			return;
		}
		Global.getSector().addScript(new SAWHananPachaOutcomeScript(hanan));
	}

	protected static void stopHananSequence() {
		java.util.List<com.fs.starfarer.api.EveryFrameScript> copy =
				new java.util.ArrayList<com.fs.starfarer.api.EveryFrameScript>(Global.getSector().getScripts());
		for (com.fs.starfarer.api.EveryFrameScript script : copy) {
			if (script instanceof SAWHananPachaOutcomeScript) {
				Global.getSector().removeScript(script);
			}
		}
	}

	public static boolean alreadyRuined(PlanetAPI hanan) {
		if (hanan == null) return false;
		if (DESC_HANAN_RUINED.equals(hanan.getCustomDescriptionId())) return true;
		MarketAPI market = hanan.getMarket();
		return market != null && market.isPlanetConditionMarketOnly() && market.hasCondition(Conditions.IRRADIATED);
	}

	protected static boolean sequenceRunning() {
		for (com.fs.starfarer.api.EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWHananPachaOutcomeScript && !script.isDone()) return true;
		}
		return false;
	}

	public static void applyVanillaKillaState() {
		SectorEntityToken killaToken = Global.getSector().getEntityById(MARKET_KILLA);
		if (!(killaToken instanceof PlanetAPI)) {
			AntebellumModPlugin.log.warn("Antebellum: killa not found for decivilization in Yma");
			return;
		}
		PlanetAPI killa = (PlanetAPI) killaToken;
		MarketAPI market = Global.getSector().getEconomy().getMarket(MARKET_KILLA);
		if (market == null) {
			market = killa.getMarket();
		}
		if (market != null && !market.isPlanetConditionMarketOnly()) {
			DecivTracker.decivilize(market, false, true);
		}

		killa.changeType(Planets.BARREN_BOMBARDED, StarSystemGenerator.random);
		killa.applySpecChanges();
		killa.setCustomDescriptionId(DESC_KILLA_RUINED);
		killa.setFaction(Factions.NEUTRAL);

		ensureKillaConditionMarket(killa);
	}

	protected static void ensureKillaConditionMarket(PlanetAPI killa) {
		if (killa.getMarket() == null) {
			Misc.initConditionMarket(killa);
		}
		MarketAPI market = killa.getMarket();
		stripColonyConditions(market);
		if (!market.hasCondition(Conditions.DECIVILIZED)) {
			market.addCondition(Conditions.DECIVILIZED);
		}
		addSurveyedRuins(market, Conditions.RUINS_WIDESPREAD);
		if (!market.hasCondition(Conditions.NO_ATMOSPHERE)) {
			market.addCondition(Conditions.NO_ATMOSPHERE);
		}
		if (!market.hasCondition(Conditions.RARE_ORE_SPARSE)) {
			market.addCondition(Conditions.RARE_ORE_SPARSE);
		}
	}

	/** Called after {@link com.fs.starfarer.api.impl.campaign.PlanetExplosionScript} finishes (lava type is overwritten). */
	public static void applyVanillaHananPachaState(PlanetAPI hanan) {
		hanan.changeType(Planets.IRRADIATED, StarSystemGenerator.random);
		hanan.getSpec().setPlanetColor(new Color(220, 245, 255, 255));
		hanan.getSpec().setAtmosphereColor(new Color(150, 120, 100, 250));
		hanan.getSpec().setCloudColor(new Color(150, 120, 120, 150));
		hanan.applySpecChanges();
		hanan.setCustomDescriptionId(DESC_HANAN_RUINED);
		hanan.setCustomInteractionDialogImageVisual(null);
		hanan.setFaction(Factions.NEUTRAL);
		hanan.removeTag(Tags.PLANET_NO_COLONIZATION);

		Misc.initConditionMarket(hanan);
		MarketAPI market = hanan.getMarket();
		market.addCondition(Conditions.DECIVILIZED);
		addSurveyedRuins(market, Conditions.RUINS_EXTENSIVE);
		market.addCondition(Conditions.IRRADIATED);
		market.addCondition(Conditions.METEOR_IMPACTS);
		market.addCondition(Conditions.ORE_MODERATE);
		market.addCondition(Conditions.RARE_ORE_SPARSE);
	}

	protected static void stripColonyConditions(MarketAPI market) {
		for (MarketConditionAPI mc : market.getConditions()) {
			if (mc.getSpec().isDecivRemove()) {
				market.removeSpecificCondition(mc.getIdForPluginModifications());
			}
		}
	}

	/**
	 * Campaign message only. Unlike Killa's decivilize intel, this does not add an intel entry.
	 */
	public static void postHananDecivilizedMessage() {
		com.fs.starfarer.api.impl.campaign.intel.MessageIntel intel =
				new com.fs.starfarer.api.impl.campaign.intel.MessageIntel(
						"Hanan Pacha - Decivilized", Misc.getNegativeHighlightColor());
		intel.setIcon(Global.getSettings().getSpriteName("intel", "deciv"));
		Global.getSector().getIntelManager().addIntel(intel);
	}

	public static void removeHananColonyIfPresent() {
		MarketAPI colony = Global.getSector().getEconomy().getMarket(ENTITY_HANAN);
		if (colony == null) {
			return;
		}
		if (!colony.isPlanetConditionMarketOnly()) {
			DecivTracker.removeColony(colony, false);
		}
	}

	protected static void addSurveyedRuins(MarketAPI market, String ruinsId) {
		if (market.hasCondition(ruinsId)) {
			market.removeCondition(ruinsId);
		}
		String id = market.addCondition(ruinsId);
		MarketConditionAPI ruins = market.getSpecificCondition(id);
		if (ruins != null) {
			ruins.setSurveyed(true);
		}
	}
}