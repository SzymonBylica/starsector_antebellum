package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactory.PatrolType;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3;
import com.fs.starfarer.api.impl.campaign.fleets.FleetParamsV3;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.fleets.PatrolAssignmentAI;
import com.fs.starfarer.api.impl.campaign.fleets.PatrolFleetManager;
import com.fs.starfarer.api.impl.campaign.fleets.PatrolFleetManager.PatrolFleetData;
import com.fs.starfarer.api.impl.campaign.fleets.PersonalFleetScript;
import com.fs.starfarer.api.impl.campaign.fleets.SDFHegemony;
import com.fs.starfarer.api.impl.campaign.fleets.SDFTriTachyon;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * During the Second AI War, turns off the Hegemony and Tri-Tachyon system defense fleets
 * and keeps one heavy patrol at each identified capital. Restores the defense fleets when the war ends.
 *
 * Hegemony capital: Chicomoztoc. Defense fleet: Core Worlds Armada, spawned by SDFHegemony from Coatl.
 * Tri-Tachyon capital fleet: Capital Assurance Reserve, spawned by SDFTriTachyon from Culann.
 * Culann is the market that script uses. Eochu Bres is not substituted.
 */
public class SAWCapitalFleets implements EveryFrameScript {

	public static final String MEM_PATROL = "$ante_saw_capitalPatrol";
	public static final String HEGEMONY_CAPITAL = "chicomoztoc";
	public static final String TRITACHYON_CAPITAL = "culann";

	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		applyWartime();
		if (Global.getSector().hasScript(SAWCapitalFleets.class)) return;
		Global.getSector().addScript(new SAWCapitalFleets());
	}

	public static void restore() {
		Global.getSector().removeScriptsOfClass(SAWCapitalFleets.class);
		despawnCapitalPatrols();
		restoreHegemonyFleet();
		restoreTriTachyonFleet();
	}

	public static void applyWartime() {
		suppressDefenseFleet(SDFHegemony.class, "Core Worlds Armada");
		suppressDefenseFleet(SDFTriTachyon.class, "Capital Assurance Reserve");
		ensureCapitalPatrol(HEGEMONY_CAPITAL, Factions.HEGEMONY, "Chicomoztoc");
		ensureCapitalPatrol(TRITACHYON_CAPITAL, Factions.TRITACHYON, "Culann");
	}

	protected static void suppressDefenseFleet(Class<?> scriptClass, String fleetName) {
		CampaignFleetAPI fleet = PersonalFleetScript.getFleet(scriptClass);
		if (fleet == null) fleet = findFleetNamed(fleetName);
		if (fleet != null) {
			AntebellumModPlugin.log.info("Antebellum: turning off capital defense fleet " + fleetName
					+ SAWLog.in(SAWLog.fleetPlace(fleet)));
			despawnFleet(fleet);
		}
		Global.getSector().removeScriptsOfClass(scriptClass);
	}

	protected static void restoreHegemonyFleet() {
		if (Global.getSector().hasScript(SDFHegemony.class)) return;
		new SDFHegemony();
		AntebellumModPlugin.log.info("Antebellum: restored capital defense fleet script for Core Worlds Armada in Aztlan");
	}

	protected static void restoreTriTachyonFleet() {
		if (Global.getSector().hasScript(SDFTriTachyon.class)) return;
		new SDFTriTachyon();
		AntebellumModPlugin.log.info("Antebellum: restored capital defense fleet script for Capital Assurance Reserve in Hybrasil");
	}

	protected static void ensureCapitalPatrol(String marketId, String factionId, String displayName) {
		MarketAPI capital = Global.getSector().getEconomy().getMarket(marketId);
		String missingKey = "$ante_saw_capitalMissing_" + marketId;
		if (capital == null || capital.getPrimaryEntity() == null) {
			if (!Global.getSector().getMemoryWithoutUpdate().getBoolean(missingKey)) {
				Global.getSector().getMemoryWithoutUpdate().set(missingKey, true);
				AntebellumModPlugin.log.info("Antebellum: capital market " + displayName + " (" + marketId
						+ ") was not found. No substitute world used.");
			}
			return;
		}
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(missingKey)) {
			Global.getSector().getMemoryWithoutUpdate().unset(missingKey);
		}
		if (!factionId.equals(capital.getFactionId())) {
			AntebellumModPlugin.log.info("Antebellum: " + capital.getName() + " is owned by " + capital.getFactionId()
					+ ", not " + factionId + ". No substitute capital used.");
			despawnCapitalPatrol(marketId);
			return;
		}
		if (findCapitalPatrol(marketId) != null) return;

		CampaignFleetAPI fleet = PatrolFleetManager.createPatrolFleet(PatrolType.HEAVY, capital, null, null, 0f);
		if (fleet == null) {
			AntebellumModPlugin.log.info("Antebellum: failed to create a heavy patrol at " + capital.getName());
			return;
		}
		enlargeCapitalPatrol(fleet, capital);
		SectorEntityToken entity = capital.getPrimaryEntity();
		entity.getContainingLocation().addEntity(fleet);
		fleet.setLocation(entity.getLocation().x, entity.getLocation().y);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_PATROL_FLEET, true);
		fleet.getMemoryWithoutUpdate().set(MEM_PATROL, marketId);
		PatrolFleetData data = new PatrolFleetData(fleet, PatrolType.HEAVY);
		data.sourceMarket = capital;
		fleet.addScript(new PatrolAssignmentAI(fleet, data));
		AntebellumModPlugin.log.info("Antebellum: heavy patrol spawned at capital " + capital.getName()
				+ " (" + fleet.getFleetPoints() + " FP).");
	}

	/** New capital patrols are 50% larger than the heavy patrol the market would otherwise spawn. */
	protected static void enlargeCapitalPatrol(CampaignFleetAPI fleet, MarketAPI capital) {
		if (fleet == null || capital == null) return;
		float before = fleet.getFleetPoints();
		if (before <= 0f) return;
		float target = before * 1.5f;
		FleetParamsV3 params = new FleetParamsV3(
				capital,
				capital.getLocationInHyperspace(),
				capital.getFactionId(),
				null,
				FleetTypes.PATROL_LARGE,
				0f, 0f, 0f, 0f, 0f, 0f, 0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		Random random = new Random();
		int guard = 0;
		try {
			while (fleet.getFleetPoints() + 0.5f < target && guard < 12) {
				float need = target - fleet.getFleetPoints();
				float beforeAdd = fleet.getFleetPoints();
				FleetFactoryV3.addFleetPoints(fleet, random, need, params,
						FleetFactoryV3.SizeFilterMode.NONE,
						"combatSmall", "combatMedium", "combatLarge");
				if (fleet.getFleetPoints() <= beforeAdd) break;
				guard++;
			}
		} catch (RuntimeException ex) {
			AntebellumModPlugin.log.info("Antebellum: could not enlarge the capital patrol at "
					+ capital.getName() + "; keeping " + fleet.getFleetPoints() + " FP.");
		}
	}

	protected static CampaignFleetAPI findCapitalPatrol(String marketId) {
		for (LocationAPI location : Global.getSector().getAllLocations()) {
			for (CampaignFleetAPI fleet : location.getFleets()) {
				if (fleet == null || !fleet.isAlive()) continue;
				if (marketId.equals(fleet.getMemoryWithoutUpdate().getString(MEM_PATROL))) return fleet;
			}
		}
		return null;
	}

	protected static void despawnCapitalPatrol(String marketId) {
		CampaignFleetAPI fleet = findCapitalPatrol(marketId);
		if (fleet != null) despawnFleet(fleet);
	}

	protected static void despawnCapitalPatrols() {
		List<CampaignFleetAPI> found = new ArrayList<CampaignFleetAPI>();
		for (LocationAPI location : Global.getSector().getAllLocations()) {
			for (CampaignFleetAPI fleet : location.getFleets()) {
				if (fleet != null && fleet.getMemoryWithoutUpdate().contains(MEM_PATROL)) found.add(fleet);
			}
		}
		for (int i = 0; i < found.size(); i++) despawnFleet(found.get(i));
	}

	protected static CampaignFleetAPI findFleetNamed(String fleetName) {
		for (LocationAPI location : Global.getSector().getAllLocations()) {
			for (CampaignFleetAPI fleet : location.getFleets()) {
				if (fleet != null && fleetName.equals(fleet.getName())) return fleet;
			}
		}
		return null;
	}

	protected static void despawnFleet(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		try {
			if (fleet.getContainingLocation() != null) Misc.fadeAndExpire(fleet);
			else fleet.despawn();
		} catch (Exception e) {
			fleet.despawn();
		}
	}

	@Override
	public boolean isDone() {
		return done || !SecondAIWar.isActive();
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (isDone()) {
			done = true;
			return;
		}
		applyWartime();
	}
}
