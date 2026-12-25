package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.impl.campaign.PlanetExplosionScript;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Campaign aftermath for the Tri-Tachyon strike on Chicomoztoc.
 * Vanilla's Sindria nuke is not visual-only: {@link PlanetExplosionScript} removes the colony,
 * turns the world into a lava planet, and writes Sindria's exploded description.
 * This class starts that same script, then replaces the Sindria text and adds the
 * remaining marks of a destroyed Hegemony capital.
 */
public class SAWAztlanNukeEffects {

	public static final String MEM_STARTED = "$ante_saw_aztlanNuke_started";
	public static final String MEM_DONE = "$ante_saw_aztlanNuke_done";
	public static final String MARKET_CHICOMOZTOC = "chicomoztoc";
	public static final String MARKET_COATL = "coatl";
	public static final String ENTITY_RELAY = "aztlan_relay";
	public static final String DESC_DESTROYED = "planet_chicomoztoc_destroyed";

	public static boolean alreadyDestroyed() {
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_DONE)) return true;
		PlanetAPI planet = chicomoztoc();
		if (planet == null) return false;
		if (DESC_DESTROYED.equals(planet.getCustomDescriptionId())) return true;
		MarketAPI market = planet.getMarket();
		return market != null && market.isPlanetConditionMarketOnly()
				&& (market.hasCondition(Conditions.DECIVILIZED) || market.hasCondition(Conditions.RUINS_VAST));
	}

	public static boolean explosionRunning() {
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof PlanetExplosionScript && !script.isDone()) return true;
		}
		return false;
	}

	/**
	 * Same trigger as vanilla {@code PK_CMD} {@code blowUpSindria}: tag the planet
	 * uncolonizable and start {@link PlanetExplosionScript}. Caden's fleet is not involved.
	 */
	public static String startNuke(PlanetAPI planet) {
		if (planet == null) return "Chicomoztoc is missing.";
		if (planet.getMarket() == null) return "Chicomoztoc has no market to destroy.";
		planet.addTag(Tags.PLANET_NO_COLONIZATION);
		new SAWPlanetExplosionScript(planet, DESC_DESTROYED);
		Global.getSector().getMemoryWithoutUpdate().set(MEM_STARTED, true);
		SAWAztlanNukeAftermathScript.ensure();
		AntebellumModPlugin.log.info("Antebellum: started the Sindria planet-explosion animation on "
				+ planet.getName() + ".");
		return null;
	}

	public static void replaceSindriaDescription(PlanetAPI planet) {
		if (planet == null) return;
		if ("planet_sindria_exploded".equals(planet.getCustomDescriptionId())
				|| planet.getCustomDescriptionId() == null
				|| DESC_DESTROYED.equals(planet.getCustomDescriptionId())) {
			planet.setCustomDescriptionId(DESC_DESTROYED);
		}
	}

	/**
	 * Vanilla already removes the colony, sets the planet to lava, and leaves an abandoned
	 * starport. {@code DecivTracker.removeColony(market, false)} does not add ruins or the
	 * decivilized condition, so those visible marks are applied here, with a destroyed-capital
	 * description and the Aztlan relay handed to Coatl when Coatl is still a Hegemony world.
	 */
	public static void applyAftermath() {
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_DONE)) return;
		PlanetAPI planet = chicomoztoc();
		if (planet == null) {
			AntebellumModPlugin.log.warn("Antebellum: Chicomoztoc was not found for the strike aftermath.");
			return;
		}

		replaceSindriaDescription(planet);
		planet.setCustomInteractionDialogImageVisual(null);
		planet.setFaction(Factions.NEUTRAL);
		planet.addTag(Tags.PLANET_NO_COLONIZATION);
		planet.removeTag(Tags.NON_CLICKABLE);

		MarketAPI market = planet.getMarket();
		if (market == null) {
			Misc.initConditionMarket(planet);
			market = planet.getMarket();
		}
		if (market != null) {
			if (!market.isPlanetConditionMarketOnly()) {
				market.setPlanetConditionMarketOnly(true);
			}
			market.setFactionId(Factions.NEUTRAL);
			if (!market.hasCondition(Conditions.DECIVILIZED)) {
				market.addCondition(Conditions.DECIVILIZED);
			}
			addSurveyedRuins(market, Conditions.RUINS_VAST);
			if (!market.hasCondition(Conditions.IRRADIATED)) {
				market.addCondition(Conditions.IRRADIATED);
			}
			market.setSize(1);
		}

		handRelayToCoatl(planet);
		Global.getSector().getMemoryWithoutUpdate().set(MEM_DONE, true);

		MessageIntel intel = new MessageIntel("Chicomoztoc - Destroyed", Misc.getNegativeHighlightColor());
		intel.setIcon(Global.getSettings().getSpriteName("intel", "deciv"));
		Global.getSector().getIntelManager().addIntel(intel);
		AntebellumModPlugin.log.info("Antebellum: applied Chicomoztoc strike aftermath. "
				+ "Colony removed by the vanilla explosion script; planet left as lava; "
				+ "description " + DESC_DESTROYED + "; decivilized, vast surveyed ruins, irradiated; "
				+ "neutral and uncolonizable; Aztlan relay handed on if Coatl remains.");
	}

	protected static void handRelayToCoatl(PlanetAPI planet) {
		StarSystemAPI system = planet.getStarSystem();
		SectorEntityToken relay = Global.getSector().getEntityById(ENTITY_RELAY);
		if (relay == null && system != null) {
			for (SectorEntityToken entity : system.getEntitiesWithTag(Tags.COMM_RELAY)) {
				relay = entity;
				break;
			}
		}
		if (relay == null) return;

		String factionId = Factions.NEUTRAL;
		MarketAPI coatl = Global.getSector().getEconomy().getMarket(MARKET_COATL);
		if (coatl == null) {
			SectorEntityToken coatlEntity = Global.getSector().getEntityById(MARKET_COATL);
			if (coatlEntity != null) coatl = coatlEntity.getMarket();
		}
		if (coatl != null && coatl.getFactionId() != null && !coatl.isPlanetConditionMarketOnly()) {
			factionId = coatl.getFactionId();
		}
		relay.setFaction(factionId);
		AntebellumModPlugin.log.info("Antebellum: Aztlan relay set to " + factionId + " after the Chicomoztoc strike.");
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

	protected static PlanetAPI chicomoztoc() {
		SectorEntityToken token = Global.getSector().getEntityById(MARKET_CHICOMOZTOC);
		if (token instanceof PlanetAPI) return (PlanetAPI) token;
		MarketAPI market = Global.getSector().getEconomy().getMarket(MARKET_CHICOMOZTOC);
		if (market != null && market.getPlanetEntity() != null) return market.getPlanetEntity();
		return null;
	}
}
