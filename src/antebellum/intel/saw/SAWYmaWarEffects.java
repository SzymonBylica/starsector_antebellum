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

	public static void applyPlaytestHananPachaPlanetKiller() {
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_HANAN_PK_DONE)) return;

		SectorEntityToken hananToken = Global.getSector().getEntityById(ENTITY_HANAN);
		if (!(hananToken instanceof PlanetAPI)) {
			AntebellumModPlugin.log.warn("Antebellum: " + ENTITY_HANAN + " not found for planet-killer event");
			return;
		}

		Global.getSector().getMemoryWithoutUpdate().set(MEM_HANAN_PK_DONE, true);
		Global.getSector().addScript(new SAWHananPachaOutcomeScript((PlanetAPI) hananToken));
	}

	public static void applyVanillaKillaState() {
		SectorEntityToken killaToken = Global.getSector().getEntityById(MARKET_KILLA);
		if (!(killaToken instanceof PlanetAPI)) {
			AntebellumModPlugin.log.warn("Antebellum: killa not found for decivilization");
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
		killa.setCustomDescriptionId("planet_killa");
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
		hanan.setCustomDescriptionId("planet_hanan_pacha");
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