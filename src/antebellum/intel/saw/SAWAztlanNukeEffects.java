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
 * Campaign aftermath for a capital strike.
 * Vanilla's Sindria nuke is not visual-only: {@link PlanetExplosionScript} removes the colony,
 * turns the world into a lava planet, and writes Sindria's exploded description.
 * This class starts that same script, then replaces the Sindria text and adds the
 * remaining marks of a destroyed capital.
 *
 * Chicomoztoc is the Tri-Tachyon Aztlan strike. Culann is the Hegemony Culann strike.
 */
public class SAWAztlanNukeEffects {

	public static final String MEM_STARTED = "$ante_saw_aztlanNuke_started";
	public static final String MEM_DONE = "$ante_saw_aztlanNuke_done";
	public static final String MARKET_CHICOMOZTOC = "chicomoztoc";
	public static final String MARKET_COATL = "coatl";
	public static final String ENTITY_RELAY = "aztlan_relay";
	public static final String DESC_DESTROYED = "planet_chicomoztoc_destroyed";

	public static final String CULANN_MEM_STARTED = "$ante_saw_culannNuke_started";
	public static final String CULANN_MEM_DONE = "$ante_saw_culannNuke_done";
	public static final String MARKET_CULANN = "culann";
	public static final String MARKET_EOCHU_BRES = "eochu_bres";
	public static final String ENTITY_HYBRASIL_RELAY = "hybrasil_relay";
	public static final String DESC_CULANN_DESTROYED = "planet_culann_destroyed";

	public static boolean alreadyDestroyed() {
		return alreadyDestroyed(MARKET_CHICOMOZTOC);
	}

	public static boolean alreadyDestroyed(String marketId) {
		Strike strike = strikeFor(marketId);
		if (strike == null) return false;
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(strike.memDone)) return true;
		PlanetAPI planet = planet(strike.marketId);
		if (planet == null) return false;
		if (strike.descId.equals(planet.getCustomDescriptionId())) return true;
		MarketAPI market = planet.getMarket();
		return market != null && market.isPlanetConditionMarketOnly()
				&& (market.hasCondition(Conditions.DECIVILIZED) || market.hasCondition(Conditions.RUINS_VAST));
	}

	public static boolean explosionRunning() {
		return explosionRunning(null);
	}

	public static boolean explosionRunning(PlanetAPI planet) {
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof PlanetExplosionScript) || script.isDone()) continue;
			if (planet == null) return true;
			if (script instanceof SAWPlanetExplosionScript
					&& ((SAWPlanetExplosionScript) script).getPlanet() == planet) {
				return true;
			}
			if (!(script instanceof SAWPlanetExplosionScript)) return true;
		}
		return false;
	}

	/**
	 * Same trigger as vanilla {@code PK_CMD} {@code blowUpSindria}: tag the planet
	 * uncolonizable and start {@link PlanetExplosionScript}. Caden's fleet is not involved.
	 */
	public static String startNuke(PlanetAPI planet) {
		return startNuke(planet, MARKET_CHICOMOZTOC);
	}

	public static String startNuke(PlanetAPI planet, String marketId) {
		Strike strike = strikeFor(marketId);
		if (strike == null) return "No strike aftermath is defined for " + marketId + ".";
		if (planet == null) return strike.placeName + " is missing.";
		if (planet.getMarket() == null) return strike.placeName + " has no market to destroy.";
		planet.addTag(Tags.PLANET_NO_COLONIZATION);
		new SAWPlanetExplosionScript(planet, strike.descId);
		Global.getSector().getMemoryWithoutUpdate().set(strike.memStarted, true);
		SAWAztlanNukeAftermathScript.ensure(strike.marketId);
		AntebellumModPlugin.log.info("Antebellum: started the Sindria planet-explosion animation on "
				+ planet.getName() + ".");
		return null;
	}

	public static void replaceSindriaDescription(PlanetAPI planet) {
		if (planet == null) return;
		Strike strike = strikeForPlanet(planet);
		String descId = strike != null ? strike.descId : DESC_DESTROYED;
		if ("planet_sindria_exploded".equals(planet.getCustomDescriptionId())
				|| planet.getCustomDescriptionId() == null
				|| descId.equals(planet.getCustomDescriptionId())) {
			planet.setCustomDescriptionId(descId);
		}
	}

	/**
	 * Vanilla already removes the colony, sets the planet to lava, and leaves an abandoned
	 * starport. {@code DecivTracker.removeColony(market, false)} does not add ruins or the
	 * decivilized condition, so those visible marks are applied here, with a destroyed-capital
	 * description and the local relay handed on when a fallback world is still living.
	 */
	public static void applyAftermath() {
		applyAftermath(MARKET_CHICOMOZTOC);
	}

	public static void applyAftermath(String marketId) {
		Strike strike = strikeFor(marketId);
		if (strike == null) {
			AntebellumModPlugin.log.warn("Antebellum: no strike aftermath for " + SAWLog.marketName(marketId) + ".");
			return;
		}
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(strike.memDone)) return;
		PlanetAPI planet = planet(strike.marketId);
		if (planet == null) {
			AntebellumModPlugin.log.warn("Antebellum: " + strike.placeName + " was not found for the strike aftermath.");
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

		handRelay(planet, strike);
		Global.getSector().getMemoryWithoutUpdate().set(strike.memDone, true);

		MessageIntel intel = new MessageIntel(strike.placeName + " - Destroyed", Misc.getNegativeHighlightColor());
		intel.setIcon(Global.getSettings().getSpriteName("intel", "deciv"));
		Global.getSector().getIntelManager().addIntel(intel);
		AntebellumModPlugin.log.info("Antebellum: applied " + strike.placeName + " strike aftermath. "
				+ "Colony removed by the vanilla explosion script; planet left as lava; "
				+ "description " + strike.descId + "; decivilized, vast surveyed ruins, irradiated; "
				+ "neutral and uncolonizable; local relay handed on if " + strike.fallbackName + " remains.");
	}

	protected static void handRelay(PlanetAPI planet, Strike strike) {
		StarSystemAPI system = planet.getStarSystem();
		SectorEntityToken relay = Global.getSector().getEntityById(strike.relayId);
		if (relay == null && system != null) {
			for (SectorEntityToken entity : system.getEntitiesWithTag(Tags.COMM_RELAY)) {
				relay = entity;
				break;
			}
		}
		if (relay == null) return;

		String factionId = Factions.NEUTRAL;
		MarketAPI fallback = Global.getSector().getEconomy().getMarket(strike.fallbackMarketId);
		if (fallback == null) {
			SectorEntityToken fallbackEntity = Global.getSector().getEntityById(strike.fallbackMarketId);
			if (fallbackEntity != null) fallback = fallbackEntity.getMarket();
		}
		if (fallback != null && fallback.getFactionId() != null && !fallback.isPlanetConditionMarketOnly()) {
			factionId = fallback.getFactionId();
		}
		relay.setFaction(factionId);
		AntebellumModPlugin.log.info("Antebellum: " + strike.placeName + " relay set to " + factionId
				+ " after the strike.");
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

	protected static PlanetAPI planet(String marketId) {
		SectorEntityToken token = Global.getSector().getEntityById(marketId);
		if (token instanceof PlanetAPI) return (PlanetAPI) token;
		MarketAPI market = Global.getSector().getEconomy().getMarket(marketId);
		if (market != null && market.getPlanetEntity() != null) return market.getPlanetEntity();
		return null;
	}

	protected static Strike strikeForPlanet(PlanetAPI planet) {
		if (planet == null) return null;
		if (MARKET_CULANN.equals(planet.getId())
				|| (planet.getMarket() != null && MARKET_CULANN.equals(planet.getMarket().getId()))) {
			return culann();
		}
		if (MARKET_CHICOMOZTOC.equals(planet.getId())
				|| (planet.getMarket() != null && MARKET_CHICOMOZTOC.equals(planet.getMarket().getId()))) {
			return chicomoztoc();
		}
		return null;
	}

	protected static Strike strikeFor(String marketId) {
		if (MARKET_CULANN.equals(marketId)) return culann();
		if (marketId == null || MARKET_CHICOMOZTOC.equals(marketId)) return chicomoztoc();
		return null;
	}

	protected static Strike chicomoztoc() {
		return new Strike(MARKET_CHICOMOZTOC, "Chicomoztoc", MEM_STARTED, MEM_DONE, DESC_DESTROYED,
				ENTITY_RELAY, MARKET_COATL, "Coatl");
	}

	protected static Strike culann() {
		return new Strike(MARKET_CULANN, "Culann", CULANN_MEM_STARTED, CULANN_MEM_DONE, DESC_CULANN_DESTROYED,
				ENTITY_HYBRASIL_RELAY, MARKET_EOCHU_BRES, "Eochu Bres");
	}

	protected static class Strike {
		final String marketId;
		final String placeName;
		final String memStarted;
		final String memDone;
		final String descId;
		final String relayId;
		final String fallbackMarketId;
		final String fallbackName;

		Strike(String marketId, String placeName, String memStarted, String memDone, String descId,
				String relayId, String fallbackMarketId, String fallbackName) {
			this.marketId = marketId;
			this.placeName = placeName;
			this.memStarted = memStarted;
			this.memDone = memDone;
			this.descId = descId;
			this.relayId = relayId;
			this.fallbackMarketId = fallbackMarketId;
			this.fallbackName = fallbackName;
		}
	}
}
