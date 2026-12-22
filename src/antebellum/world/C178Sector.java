package antebellum.world;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI.SurveyLevel;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Industries;
import com.fs.starfarer.api.impl.campaign.ids.Planets;
import com.fs.starfarer.api.impl.campaign.ids.Submarkets;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.procgen.StarSystemGenerator;

import antebellum.AntebellumModPlugin;
import antebellum.AnteIds;

/**
 * Turns the vanilla c206 sector into its c178 state. Runs from onNewGame(), after vanilla sector generation and
 * before the economy loads, so the replaced econ JSON files and the markets added here are stepped together.
 * Qaras, Epiphany, Kanni and the Askonia markets come from the replaced data/campaign/econ files.
 */
public class C178Sector {

	public static void apply(SectorAPI sector) {
		sector.getClock().set(AnteIds.START_CYCLE, 1, 1);

		reviveYma(sector);

		reassignObjectives(sector.getStarSystem("Yma"), Factions.PIRATES, Factions.HEGEMONY);
		reassignObjectives(sector.getStarSystem("Al Gebbar"), Factions.LUDDIC_PATH, Factions.INDEPENDENT);
		reassignObjectives(sector.getStarSystem("Kumari Kandam"), Factions.PIRATES, Factions.INDEPENDENT);
		reassignObjectives(sector.getStarSystem("Askonia"), Factions.DIKTAT, AnteIds.CHARTERY);
	}

	protected static void reviveYma(SectorAPI sector) {
		SectorEntityToken hananToken = sector.getEntityById("hanan_pacha");
		if (hananToken instanceof PlanetAPI) {
			PlanetAPI hanan = (PlanetAPI) hananToken;
			hanan.changeType(Planets.PLANET_TERRAN, StarSystemGenerator.random);
			hanan.applySpecChanges();
			addMarket(hanan, "hanan_pacha", Factions.INDEPENDENT, 6,
					new String[] {
						Conditions.HABITABLE,
						Conditions.MILD_CLIMATE,
						Conditions.FARMLAND_RICH,
						Conditions.ORGANICS_COMMON,
						Conditions.ORE_MODERATE,
						Conditions.RARE_ORE_SPARSE,
					},
					new String[] {
						Industries.POPULATION,
						Industries.SPACEPORT,
						Industries.FARMING,
						Industries.LIGHTINDUSTRY,
						Industries.GROUNDDEFENSES,
						Industries.PATROLHQ,
					});
		} else {
			AntebellumModPlugin.log.error("Antebellum: hanan_pacha not found, Yma left as vanilla");
		}

		SectorEntityToken killaToken = sector.getEntityById("killa");
		if (killaToken instanceof PlanetAPI) {
			addMarket((PlanetAPI) killaToken, "killa", Factions.INDEPENDENT, 4,
					new String[] {
						Conditions.NO_ATMOSPHERE,
						Conditions.LOW_GRAVITY,
						Conditions.ORE_MODERATE,
						Conditions.RARE_ORE_SPARSE,
					},
					new String[] {
						Industries.POPULATION,
						Industries.SPACEPORT,
						Industries.MINING,
						Industries.REFINING,
						Industries.GROUNDDEFENSES,
					});
		} else {
			AntebellumModPlugin.log.error("Antebellum: killa not found, Yma left as vanilla");
		}

		SectorEntityToken mirror = sector.getEntityById("qaras_mirror1");
		if (mirror != null) mirror.setFaction(Factions.HEGEMONY);
	}

	/**
	 * Replaces the planet's condition-only market (vanilla's decivilized ruin) with an inhabited one.
	 * Mirrors what the econ JSON loader sets up for vanilla markets: open, black and storage submarkets,
	 * a military submarket when there is a patrol HQ, and the faction's default tariff.
	 */
	protected static MarketAPI addMarket(PlanetAPI planet, String marketId, String factionId, int size,
			String[] conditions, String[] industries) {
		MarketAPI market = Global.getFactory().createMarket(marketId, planet.getName(), size);
		market.setFactionId(factionId);
		market.setPrimaryEntity(planet);
		market.setSurveyLevel(SurveyLevel.FULL);

		market.addCondition("population_" + size);
		for (String id : conditions) market.addCondition(id);

		boolean military = false;
		for (String id : industries) {
			market.addIndustry(id);
			if (Industries.PATROLHQ.equals(id) || Industries.MILITARYBASE.equals(id)) military = true;
		}

		market.addSubmarket(Submarkets.SUBMARKET_OPEN);
		market.addSubmarket(Submarkets.SUBMARKET_BLACK);
		market.addSubmarket(Submarkets.SUBMARKET_STORAGE);
		if (military) market.addSubmarket(Submarkets.GENERIC_MILITARY);

		market.getTariff().modifyFlat("default_tariff", market.getFaction().getTariffFraction());

		planet.setMarket(market);
		planet.setFaction(factionId);
		market.reapplyIndustries();
		// chatter and junk are added for every market by the core plugin's onNewGameAfterEconomyLoad()
		Global.getSector().getEconomy().addMarket(market, false);
		return market;
	}

	protected static void reassignObjectives(StarSystemAPI system, String fromFaction, String toFaction) {
		if (system == null) {
			AntebellumModPlugin.log.error("Antebellum: star system not found while reassigning objectives to " + toFaction);
			return;
		}
		for (SectorEntityToken entity : system.getEntitiesWithTag(Tags.OBJECTIVE)) {
			if (entity.getFaction() != null && fromFaction.equals(entity.getFaction().getId())) {
				entity.setFaction(toFaction);
			}
		}
	}
}
