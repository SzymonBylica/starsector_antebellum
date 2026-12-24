package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3;
import com.fs.starfarer.api.impl.campaign.fleets.FleetParamsV3;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Second AI War Hegemony supply convoy. A small trade fleet leaves a large Hegemony world
 * and lands on a planet in Valhalla or Yma. Ragnar is a star in Valhalla, and Ragnar Complex
 * is a station, so a Ragnar request uses a Valhalla planet.
 *
 * The fleet is flagged {@code $isTradeFleet}, so war scoring and commerce-raider intercepts
 * treat it as a trade fleet. Commerce raider behavior is unchanged.
 */
public class SAWSupplyFleetMission implements EveryFrameScript {

	public static final String[] SOURCES = {"jangala", "chicomoztoc", "eventide"};
	public static final String[] SOURCE_NAMES = {"Jangala", "Chicomoztoc", "Eventide"};
	public static final String[] SOURCE_SYSTEMS = {"corvus", "aztlan", "samarra"};

	/** Inhabited planet markets. Stations, including Ragnar Complex, are not landing sites. */
	public static final String[] DESTINATIONS = {
			"raesvelg", "skathi",
			"qaras", "hanan_pacha", "killa", "salamanca",
	};
	public static final String[] DESTINATION_NAMES = {
			"Raesvelg", "Skathi",
			"Qaras", "Hanan Pacha", "Killa", "Salamanca",
	};
	public static final String[] DESTINATION_SYSTEMS = {
			"valhalla", "valhalla",
			"yma", "yma", "yma", "yma",
	};

	public static final float COMBAT_FP = 10f;
	public static final float FREIGHTER_FP = 40f;
	public static final float TRAVEL_DAYS = 90f;
	public static final float LANDING_MARGIN = 250f;
	public static final float LOST_FRACTION = 0.33f;
	public static final int MAX_ACTIVE = 4;
	public static final int SCHEDULER_MAX_ACTIVE = 2;

	public static final String MEM_FLEET = "$ante_saw_supplyFleet";

	protected String sourceId;
	protected String destId;
	protected String destNote;
	protected CampaignFleetAPI fleet;
	protected float spawnFP;
	protected long startTimestamp;
	protected boolean arrived;
	protected boolean done;
	protected boolean outcomeLogged;

	public static String spawn(String args) {
		if (!SecondAIWar.isActive()) {
			return spawnFailure("The Second AI War event is not running. Use AnteWarStart first.");
		}
		if (activeCount() >= MAX_ACTIVE) {
			return spawnFailure("Four supply fleets are already active.");
		}
		ResolveResult resolved = resolve(args);
		if (!resolved.ok) return spawnFailure(resolved.error);

		SAWSupplyFleetMission mission = new SAWSupplyFleetMission();
		String error = mission.begin(resolved);
		if (error != null) return spawnFailure(error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	public static int activeCount() {
		int count = 0;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWSupplyFleetMission && !script.isDone()) count++;
		}
		return count;
	}

	public static void abortAll() {
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(Global.getSector().getScripts());
		for (int i = 0; i < copy.size(); i++) {
			EveryFrameScript script = copy.get(i);
			if (script instanceof SAWSupplyFleetMission) {
				((SAWSupplyFleetMission) script).abortBecauseWarEnded();
			}
		}
	}

	public static String describeOptions() {
		return "Sources: Jangala [jangala] in Corvus, Chicomoztoc [chicomoztoc] in Aztlan, Eventide [eventide] in Samarra. "
				+ "Destinations: Raesvelg [raesvelg] and Skathi [skathi] in Valhalla; "
				+ "Qaras [qaras], Hanan Pacha [hanan_pacha], Killa [killa], and Salamanca [salamanca] in Yma. "
				+ "Valhalla or Yma picks a planet in that system. "
				+ "Ragnar is a star in Valhalla, and Ragnar Complex is a station, so ragnar uses Raesvelg or Skathi. "
				+ "random picks a source and a destination. The war must be running.";
	}

	protected static class ResolveResult {
		boolean ok;
		String error;
		String sourceId;
		String destId;
		String destNote;
	}

	public static ResolveResult resolve(String args) {
		ResolveResult result = new ResolveResult();
		String raw = args == null ? "" : args.trim();
		Random random = new Random();
		if (raw.isEmpty() || "random".equalsIgnoreCase(raw)) {
			result.destId = DESTINATIONS[random.nextInt(DESTINATIONS.length)];
			result.sourceId = SOURCES[random.nextInt(SOURCES.length)];
			result.ok = true;
			return result;
		}
		String[] parts = raw.split("\\s+");
		String dest = matchDestination(parts[0], random, result);
		if (dest == null) {
			result.error = "\"" + parts[0] + "\" did not match a supply destination. " + describeOptions();
			return result;
		}
		result.destId = dest;
		if (parts.length > 2) {
			result.error = "Use a destination and an optional source. " + describeOptions();
			return result;
		}
		if (parts.length == 2) {
			String source = matchSource(parts[1]);
			if (source == null) {
				result.error = "\"" + parts[1] + "\" did not match Jangala, Chicomoztoc, or Eventide.";
				return result;
			}
			result.sourceId = source;
		} else {
			result.sourceId = SOURCES[random.nextInt(SOURCES.length)];
		}
		result.ok = true;
		return result;
	}

	protected static String matchDestination(String token, Random random, ResolveResult result) {
		String norm = normalize(token);
		if ("valhalla".equals(norm)) {
			return random.nextBoolean() ? "raesvelg" : "skathi";
		}
		if ("yma".equals(norm)) {
			String[] yma = {"qaras", "hanan_pacha", "killa", "salamanca"};
			return yma[random.nextInt(yma.length)];
		}
		if ("ragnar".equals(norm) || "ragnarcomplex".equals(norm)) {
			result.destNote = "Ragnar is a star in Valhalla, and Ragnar Complex is a station, so the fleet lands on a Valhalla planet.";
			return random.nextBoolean() ? "raesvelg" : "skathi";
		}
		if ("hananpacha".equals(norm)) return "hanan_pacha";
		for (int i = 0; i < DESTINATIONS.length; i++) {
			if (norm.equals(normalize(DESTINATIONS[i])) || norm.equals(normalize(DESTINATION_NAMES[i]))) {
				return DESTINATIONS[i];
			}
		}
		return null;
	}

	protected static String matchSource(String token) {
		String norm = normalize(token);
		if ("jangala".equals(norm) || "corvus".equals(norm)) return "jangala";
		if ("chicomoztoc".equals(norm) || "aztlan".equals(norm)) return "chicomoztoc";
		if ("eventide".equals(norm) || "samarra".equals(norm)) return "eventide";
		return null;
	}

	protected static String normalize(String value) {
		if (value == null) return "";
		return value.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "");
	}

	protected String begin(ResolveResult resolved) {
		sourceId = resolved.sourceId;
		destId = resolved.destId;
		destNote = resolved.destNote;
		MarketAPI source = market(sourceId);
		MarketAPI dest = market(destId);
		if (source == null || source.getPrimaryEntity() == null) return "Source world " + sourceId + " is missing.";
		if (!Factions.HEGEMONY.equals(source.getFactionId())) {
			return source.getName() + " is not a Hegemony world.";
		}
		if (!landable(dest)) return "Destination " + destId + " is not a landable planet market.";

		fleet = createFleet(source);
		if (fleet == null) return "Failed to create the supply fleet at " + source.getName() + ".";
		spawnFP = Math.max(1f, fleet.getFleetPoints());
		startTimestamp = Global.getSector().getClock().getTimestamp();
		giveTravel();
		String message = describeSpawn();
		AntebellumModPlugin.log.info("Antebellum: supply-fleet start " + message);
		return null;
	}

	protected CampaignFleetAPI createFleet(MarketAPI source) {
		FleetParamsV3 params = new FleetParamsV3(
				source,
				source.getLocationInHyperspace(),
				Factions.HEGEMONY,
				null,
				FleetTypes.TRADE,
				COMBAT_FP,
				FREIGHTER_FP, 0f, 0f, 0f, 0f,
				0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		params.maxShipSize = 3;
		CampaignFleetAPI created = FleetFactoryV3.createFleet(params);
		if (created == null || created.isEmpty()) return null;
		created.setFaction(Factions.HEGEMONY, true);
		created.setNoAutoDespawn(Boolean.TRUE);
		created.setName("Hegemony Supply Fleet");
		created.getMemoryWithoutUpdate().set(MEM_FLEET, true);
		created.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_TRADE_FLEET, true);
		created.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_SOURCE_MARKET, source.getId());
		source.getContainingLocation().spawnFleet(source.getPrimaryEntity(), 80f, 0f, created);
		return created;
	}

	protected String describeSpawn() {
		String text = "Hegemony supply fleet from " + sourceName() + " to " + destName()
				+ " (" + (int) spawnFP + " FP). The fleet is a trade fleet and lands on the planet.";
		if (destNote != null) text = text + " " + destNote;
		return text;
	}

	protected void giveTravel() {
		MarketAPI dest = market(destId);
		if (!fleetAlive(fleet) || dest == null || dest.getPrimaryEntity() == null) return;
		if (assignmentIs(FleetAssignment.GO_TO_LOCATION, dest.getPrimaryEntity())) return;
		fleet.clearAssignments();
		fleet.addAssignment(FleetAssignment.GO_TO_LOCATION, dest.getPrimaryEntity(), TRAVEL_DAYS,
				"carrying supplies to " + dest.getName());
	}

	@Override
	public boolean isDone() {
		return done;
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (done) return;
		if (!SecondAIWar.isActive()) {
			abortBecauseWarEnded();
			return;
		}
		if (!fleetAlive(fleet) || fleet.isEmpty() || fleetLost()) {
			lose(fleetLost() ? "The supply fleet was heavily damaged." : "The supply fleet was destroyed.");
			return;
		}
		noteArrival();
		if (landed()) {
			land();
			return;
		}
		if (Global.getSector().getClock().getElapsedDaysSince(startTimestamp) >= TRAVEL_DAYS) {
			lose("The supply fleet did not land within 90 days.");
			return;
		}
		giveTravel();
	}

	protected void noteArrival() {
		if (arrived || !fleetAlive(fleet)) return;
		StarSystemAPI system = destSystem();
		if (system == null || fleet.getContainingLocation() != system) return;
		arrived = true;
		String text = "Hegemony supply fleet arrived in " + system.getName() + " bound for " + destName() + ".";
		AntebellumModPlugin.log.info("Antebellum: supply-fleet arrival " + text);
	}

	protected boolean landed() {
		MarketAPI dest = market(destId);
		if (!fleetAlive(fleet) || dest == null || dest.getPrimaryEntity() == null) return false;
		SectorEntityToken planet = dest.getPrimaryEntity();
		if (fleet.getContainingLocation() != planet.getContainingLocation()) return false;
		float reach = planet.getRadius() + fleet.getRadius() + LANDING_MARGIN;
		return Misc.getDistance(fleet, planet) <= reach;
	}

	protected void land() {
		if (outcomeLogged) return;
		outcomeLogged = true;
		String text = "Hegemony supply fleet landed at " + destName() + ".";
		AntebellumModPlugin.log.info("Antebellum: supply-fleet landing " + text);
		despawnFleet(fleet);
		done = true;
	}

	protected void lose(String reason) {
		if (outcomeLogged) return;
		outcomeLogged = true;
		String text = "Hegemony supply fleet lost: " + reason;
		AntebellumModPlugin.log.info("Antebellum: supply-fleet loss " + text);
		despawnFleet(fleet);
		done = true;
	}

	protected void abortBecauseWarEnded() {
		if (done) return;
		lose("War ended; supply fleet cancelled.");
	}

	protected boolean fleetLost() {
		if (!fleetAlive(fleet) || spawnFP <= 0f) return false;
		return fleet.getFleetPoints() <= spawnFP * LOST_FRACTION;
	}

	protected boolean assignmentIs(FleetAssignment assignment, SectorEntityToken target) {
		if (!fleetAlive(fleet) || fleet.getCurrentAssignment() == null) return false;
		if (fleet.getCurrentAssignment().getAssignment() != assignment) return false;
		return target == null || fleet.getCurrentAssignment().getTarget() == target;
	}

	protected boolean fleetAlive(CampaignFleetAPI candidate) {
		return candidate != null && candidate.isAlive() && candidate.getContainingLocation() != null
				&& !candidate.isDespawning();
	}

	protected void despawnFleet(CampaignFleetAPI candidate) {
		if (candidate == null) return;
		try {
			if (candidate.getContainingLocation() != null) Misc.fadeAndExpire(candidate);
			else candidate.despawn();
		} catch (Exception e) {
			candidate.despawn();
		}
	}

	protected StarSystemAPI destSystem() {
		MarketAPI dest = market(destId);
		if (dest == null || dest.getContainingLocation() == null) return null;
		if (dest.getContainingLocation() instanceof StarSystemAPI) {
			return (StarSystemAPI) dest.getContainingLocation();
		}
		return null;
	}

	protected static boolean landable(MarketAPI dest) {
		if (dest == null || dest.getPrimaryEntity() == null) return false;
		if (dest.isPlanetConditionMarketOnly()) return false;
		PlanetAPI planet = dest.getPlanetEntity();
		return planet != null && planet.getMarket() == dest;
	}

	protected static MarketAPI market(String id) {
		return Global.getSector().getEconomy().getMarket(id);
	}

	protected String sourceName() {
		MarketAPI source = market(sourceId);
		if (source != null && source.getName() != null) return source.getName();
		return sourceId;
	}

	protected String destName() {
		MarketAPI dest = market(destId);
		if (dest != null && dest.getName() != null) return dest.getName();
		return destId;
	}

	public static String spawnFailure(String reason) {
		String message = "Supply fleet failed: " + reason;
		AntebellumModPlugin.log.info("Antebellum: supply-fleet loss " + message);
		return message;
	}
}
