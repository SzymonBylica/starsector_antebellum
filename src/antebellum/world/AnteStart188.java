package antebellum.world;

import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Industries;

import antebellum.AnteIds;
import antebellum.AntebellumModPlugin;
import antebellum.econ.AnteRaesvelgHydroponics;
import antebellum.intel.saw.SecondAIWar;

/**
 * Startup script for the live new-game choice.
 * Sets the visible campaign date to February 1, cycle 188. The Second AI War does not start in this script.
 * The war starts on its own at the beginning of March, cycle 189. Debug can still start it earlier.
 * Askonia stays vanilla: Sindrian Diktat on the intel tab, Lion's Guard hidden, and vanilla markets.
 * Raesvelg changes for this February 188 start are applied here, not by editing vanilla Valhalla data.
 * Does not run AnteStart179 or the Chartery of Opis setup.
 * The coming-soon Cycle 179 start does not call this script.
 * The shared Antebellum map is applied by AnteSector before this script runs.
 */
public class AnteStart188 {

	private AnteStart188() {
	}

	/** Live-start Askonia, date, and the February 188 Raesvelg colony. Does not start the Second AI War. */
	public static void apply(SectorAPI sector) {
		if (sector == null) return;
		prepareVanillaAskonia(sector);
		applyRaesvelg(sector);
		setDate(sector);
	}

	/**
	 * February 188 start only. Raesvelg still has its wartime hydroponics, and refining is
	 * removed so the colony is not overloaded. A later start date must not reuse this blindly:
	 * by a later date the farms may already be gone, and vanilla Raesvelg still has refining.
	 * Does not add vanilla farming or farmland, and does not destroy the farms.
	 */
	public static void applyRaesvelg(SectorAPI sector) {
		if (sector == null) return;
		MarketAPI market = sector.getEconomy() != null ? sector.getEconomy().getMarket("raesvelg") : null;
		if (market == null) {
			SectorEntityToken token = sector.getEntityById("raesvelg");
			if (token != null) market = token.getMarket();
		}
		if (market == null) {
			AntebellumModPlugin.log.warn("Antebellum: AnteStart188 could not find the Raesvelg market in Valhalla");
			return;
		}
		if (market.hasCondition(AnteRaesvelgHydroponics.ID)) {
			market.removeCondition(AnteRaesvelgHydroponics.ID);
		}
		if (!market.hasIndustry(AnteRaesvelgHydroponics.ID)) {
			market.addIndustry(AnteRaesvelgHydroponics.ID);
		}
		if (market.hasIndustry(Industries.REFINING)) {
			market.removeIndustry(Industries.REFINING, MarketAPI.MarketInteractionMode.REMOTE, false);
		}
		market.reapplyIndustries();
		SectorEntityToken planet = market.getPrimaryEntity();
		if (planet == null) planet = sector.getEntityById("raesvelg");
		if (planet instanceof PlanetAPI) {
			planet.setCustomDescriptionId("planet_raesvelg_188");
		}
		AntebellumModPlugin.log.info("Antebellum: AnteStart188 gave Raesvelg wartime hydroponics and removed refining");
	}

	/**
	 * Leaves Askonia as vanilla: the Sindrian Diktat stays on the intel tab.
	 * Lion's Guard is a Diktat sub-faction and stays hidden, matching vanilla.
	 * The unused Chartery faction stays off the intel tab.
	 */
	public static void prepareVanillaAskonia(SectorAPI sector) {
		if (sector == null) return;
		show(sector, Factions.DIKTAT);
		hide(sector, Factions.LIONS_GUARD);
		hide(sector, AnteIds.CHARTERY);
		AntebellumModPlugin.log.info("Antebellum: AnteStart188 left Askonia as vanilla");
	}

	/**
	 * A live-start save created before this hide still has Lion's Guard marked visible.
	 * Reapply only that hide, so a Cycle 179 save that hid the Diktat is left alone.
	 */
	public static void hideLionsGuard(SectorAPI sector) {
		if (sector == null) return;
		hide(sector, Factions.LIONS_GUARD);
	}

	public static void setDate(SectorAPI sector) {
		if (sector == null) return;
		sector.getClock().set(AnteIds.LIVE_START_CYCLE, AnteIds.LIVE_START_CALENDAR_MONTH, AnteIds.LIVE_START_DAY);
		AntebellumModPlugin.log.info("Antebellum: AnteStart188 set the campaign date to "
				+ sector.getClock().getDateString());
	}

	public static void startWar() {
		if (SecondAIWar.hasEnded() || SecondAIWar.isActive()) return;
		SecondAIWar.start(null);
		AntebellumModPlugin.log.info("Antebellum: AnteStart188 started the Second AI War");
	}

	protected static void show(SectorAPI sector, String factionId) {
		FactionAPI faction = sector.getFaction(factionId);
		if (faction != null) faction.setShowInIntelTab(true);
	}

	protected static void hide(SectorAPI sector, String factionId) {
		FactionAPI faction = sector.getFaction(factionId);
		if (faction != null) faction.setShowInIntelTab(false);
	}
}
