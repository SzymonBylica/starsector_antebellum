package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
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
 * Second AI War supply convoy. A small trade fleet leaves a large world of its faction
 * and delivers to a market owned by that same faction. Planets and stations both count.
 * A missing or wrong-faction destination is skipped.
 *
 * The fleet is flagged {@code $isTradeFleet}, so war scoring treats it as a trade fleet.
 * Commerce raiders can intercept a Hegemony convoy. The same size and flag let the Hegemony
 * hunt a Tri-Tachyon convoy.
 */
public class SAWSupplyFleetMission implements EveryFrameScript {

	public static final String[] HEG_SOURCES = {"jangala", "chicomoztoc", "eventide"};
	public static final String[] HEG_SOURCE_NAMES = {"Jangala", "Chicomoztoc", "Eventide"};
	public static final String[] TT_SOURCES = {"culann", "eochu_bres"};
	public static final String[] TT_SOURCE_NAMES = {"Culann", "Eochu Bres"};

	public static final String[] HEG_DESTINATIONS = {"raesvelg", "qaras", "ragnar_complex", "arcadia_station"};
	public static final String[] HEG_DESTINATION_NAMES = {"Raesvelg", "Qaras", "Ragnar Complex", "Citadel Arcadia"};
	public static final String[] TT_DESTINATIONS = {"skathi", "port_tse", "tibicena"};
	public static final String[] TT_DESTINATION_NAMES = {"Skathi", "Port Tse", "Tibicena"};

	public static final float COMBAT_FP = 20f;
	public static final float FREIGHTER_FP = 40f;
	public static final float TRAVEL_DAYS = 90f;
	/** Shorter than a vanilla trade unload orbit, which is half of the market-size orbit. */
	public static final float ORBIT_DAYS = 1f;
	public static final float DELIVERY_MARGIN = 250f;
	public static final float LOST_FRACTION = 0.33f;
	public static final int MAX_ACTIVE = 4;

	public static final String MEM_FLEET = "$ante_saw_supplyFleet";

	protected String factionId;
	protected String sourceId;
	protected String destId;
	protected CampaignFleetAPI fleet;
	protected float spawnFP;
	protected float lastFP;
	protected long startTimestamp;
	protected boolean arrived;
	protected boolean orbiting;
	protected boolean landing;
	protected long orbitTimestamp;
	protected float orbitDays;
	protected boolean done;
	protected boolean outcomeLogged;

	public static String spawn(String args) {
		if (!SecondAIWar.isActive()) {
			return spawnFailure("The Second AI War event is not running. Use AnteWarStart first.");
		}
		ResolveResult resolved = resolve(args);
		if (!resolved.ok) return spawnFailure(resolved.error);
		if (activeCount(resolved.factionId) >= MAX_ACTIVE) {
			return spawnFailure("Four " + factionName(resolved.factionId) + " supply fleets are already active.");
		}

		SAWSupplyFleetMission mission = new SAWSupplyFleetMission();
		String error = mission.begin(resolved);
		if (error != null) return spawnFailure(error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	public static int activeCount() {
		return activeCount(null);
	}

	public static int activeCount(String factionId) {
		int count = 0;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof SAWSupplyFleetMission) || script.isDone()) continue;
			SAWSupplyFleetMission mission = (SAWSupplyFleetMission) script;
			if (factionId == null || factionId.equals(mission.factionId)) count++;
		}
		return count;
	}

	public static boolean isDestinationActive(String destId) {
		if (destId == null) return false;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof SAWSupplyFleetMission) || script.isDone()) continue;
			if (destId.equals(((SAWSupplyFleetMission) script).destId)) return true;
		}
		return false;
	}

	public static boolean destinationOwned(String destId, String factionId) {
		return ownedMarket(destId, factionId);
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
		return "Faction: hegemony or tritachyon. "
				+ "Hegemony sources: Jangala [jangala], Chicomoztoc [chicomoztoc], Eventide [eventide]. "
				+ "Hegemony destinations: Raesvelg [raesvelg], Qaras [qaras], Ragnar Complex [ragnar_complex], Citadel Arcadia [arcadia_station]. "
				+ "Tri-Tachyon sources: Culann [culann], Eochu Bres [eochu_bres]. "
				+ "Tri-Tachyon destinations: Skathi [skathi], Port Tse [port_tse], Tibicena [tibicena]. "
				+ "A destination must still be owned by the sending faction. "
				+ "random picks a faction, a source, and a valid destination. The war must be running.";
	}

	protected static class ResolveResult {
		boolean ok;
		String error;
		String factionId;
		String sourceId;
		String destId;
	}

	public static ResolveResult resolve(String args) {
		ResolveResult result = new ResolveResult();
		String raw = args == null ? "" : args.trim();
		Random random = new Random();
		String[] parts = raw.length() == 0 ? new String[0] : raw.split("\\s+");
		int index = 0;
		if (parts.length > 0 && matchFaction(parts[0]) != null) {
			result.factionId = matchFaction(parts[0]);
			index = 1;
		}
		if (parts.length == index || (parts.length == index + 1 && "random".equalsIgnoreCase(parts[index]))) {
			if (result.factionId == null) {
				result.factionId = random.nextBoolean() ? Factions.HEGEMONY : Factions.TRITACHYON;
			}
			result.destId = pickOwnedDestination(result.factionId, random);
			result.sourceId = pickSource(result.factionId, random);
			if (result.destId == null) {
				result.error = "No " + factionName(result.factionId) + " supply destination is currently owned by that faction.";
				return result;
			}
			if (result.sourceId == null) {
				result.error = "No " + factionName(result.factionId) + " supply source is currently owned by that faction.";
				return result;
			}
			result.ok = true;
			return result;
		}
		String destToken = parts[index];
		String destFaction = factionForDestination(destToken);
		if (result.factionId == null) result.factionId = destFaction;
		if (result.factionId == null) {
			result.error = "\"" + destToken + "\" did not match a supply destination. " + describeOptions();
			return result;
		}
		if (destFaction != null && !destFaction.equals(result.factionId)) {
			result.error = destinationName(destToken) + " is not a " + factionName(result.factionId) + " destination.";
			return result;
		}
		String destId = matchDestination(result.factionId, destToken);
		if (destId == null) {
			result.error = "\"" + destToken + "\" did not match a supply destination. " + describeOptions();
			return result;
		}
		result.destId = destId;
		if (parts.length > index + 2) {
			result.error = "Use an optional faction, a destination, and an optional source. " + describeOptions();
			return result;
		}
		if (parts.length == index + 2) {
			String source = matchSource(result.factionId, parts[index + 1]);
			if (source == null) {
				result.error = "\"" + parts[index + 1] + "\" did not match a " + factionName(result.factionId) + " supply source.";
				return result;
			}
			result.sourceId = source;
		} else {
			result.sourceId = pickSource(result.factionId, random);
			if (result.sourceId == null) {
				result.error = "No " + factionName(result.factionId) + " supply source is currently owned by that faction.";
				return result;
			}
		}
		result.ok = true;
		return result;
	}

	protected static String pickOwnedDestination(String factionId, Random random) {
		String[] ids = destinations(factionId);
		List<String> open = new ArrayList<String>();
		for (int i = 0; i < ids.length; i++) {
			if (ownedMarket(ids[i], factionId)) open.add(ids[i]);
		}
		if (open.isEmpty()) return null;
		return open.get(random.nextInt(open.size()));
	}

	protected static String pickSource(String factionId, Random random) {
		String[] ids = sources(factionId);
		List<String> open = new ArrayList<String>();
		for (int i = 0; i < ids.length; i++) {
			if (ownedMarket(ids[i], factionId)) open.add(ids[i]);
		}
		if (open.isEmpty()) return null;
		return open.get(random.nextInt(open.size()));
	}

	protected static boolean ownedMarket(String id, String factionId) {
		MarketAPI market = market(id);
		return market != null && market.getPrimaryEntity() != null && factionId.equals(market.getFactionId())
				&& !market.isPlanetConditionMarketOnly();
	}

	protected static String[] sources(String factionId) {
		return Factions.TRITACHYON.equals(factionId) ? TT_SOURCES : HEG_SOURCES;
	}

	protected static String[] destinations(String factionId) {
		return Factions.TRITACHYON.equals(factionId) ? TT_DESTINATIONS : HEG_DESTINATIONS;
	}

	protected static String matchFaction(String token) {
		String norm = normalize(token);
		if ("hegemony".equals(norm) || "heg".equals(norm)) return Factions.HEGEMONY;
		if ("tritachyon".equals(norm) || "tritach".equals(norm) || "tt".equals(norm)) return Factions.TRITACHYON;
		return null;
	}

	protected static String factionForDestination(String token) {
		if (matchDestination(Factions.HEGEMONY, token) != null) return Factions.HEGEMONY;
		if (matchDestination(Factions.TRITACHYON, token) != null) return Factions.TRITACHYON;
		return null;
	}

	protected static String matchDestination(String factionId, String token) {
		String norm = normalize(token);
		if (Factions.HEGEMONY.equals(factionId)) {
			if ("quaras".equals(norm)) return "qaras";
			if ("ragnar".equals(norm) || "ragnarcomplex".equals(norm)) return "ragnar_complex";
			if ("citadelarcadia".equals(norm) || "arcadia".equals(norm)) return "arcadia_station";
		}
		if (Factions.TRITACHYON.equals(factionId) && "porttse".equals(norm)) return "port_tse";
		String[] ids = destinations(factionId);
		String[] names = Factions.TRITACHYON.equals(factionId) ? TT_DESTINATION_NAMES : HEG_DESTINATION_NAMES;
		for (int i = 0; i < ids.length; i++) {
			if (norm.equals(normalize(ids[i])) || norm.equals(normalize(names[i]))) return ids[i];
		}
		return null;
	}

	protected static String destinationName(String token) {
		String heg = matchDestination(Factions.HEGEMONY, token);
		if (heg != null) return heg;
		String tt = matchDestination(Factions.TRITACHYON, token);
		return tt != null ? tt : token;
	}

	protected static String matchSource(String factionId, String token) {
		String norm = normalize(token);
		String[] ids = sources(factionId);
		String[] names = Factions.TRITACHYON.equals(factionId) ? TT_SOURCE_NAMES : HEG_SOURCE_NAMES;
		for (int i = 0; i < ids.length; i++) {
			if (norm.equals(normalize(ids[i])) || norm.equals(normalize(names[i]))) return ids[i];
		}
		if (Factions.HEGEMONY.equals(factionId)) {
			if ("corvus".equals(norm)) return "jangala";
			if ("aztlan".equals(norm)) return "chicomoztoc";
			if ("samarra".equals(norm)) return "eventide";
		}
		if (Factions.TRITACHYON.equals(factionId) && "hybrasil".equals(norm)) return "culann";
		return null;
	}

	protected static String normalize(String value) {
		if (value == null) return "";
		return value.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "");
	}

	protected static String factionName(String factionId) {
		if (Factions.TRITACHYON.equals(factionId)) return "Tri-Tachyon";
		return "Hegemony";
	}

	protected String begin(ResolveResult resolved) {
		factionId = resolved.factionId;
		sourceId = resolved.sourceId;
		destId = resolved.destId;
		MarketAPI source = market(sourceId);
		MarketAPI dest = market(destId);
		if (source == null || source.getPrimaryEntity() == null) return "Source world " + sourceId + " is missing.";
		if (!factionId.equals(source.getFactionId())) {
			return source.getName() + " is not owned by " + factionName(factionId) + ".";
		}
		if (dest == null || dest.getPrimaryEntity() == null) return "Destination " + destId + " is missing.";
		if (!factionId.equals(dest.getFactionId())) {
			return dest.getName() + " is not owned by " + factionName(factionId) + ".";
		}
		if (dest.isPlanetConditionMarketOnly()) return "Destination " + destId + " is not a faction market.";

		fleet = createFleet(source);
		if (fleet == null) return "Failed to create the supply fleet at " + source.getName() + ".";
		spawnFP = Math.max(1f, fleet.getFleetPoints());
		lastFP = spawnFP;
		startTimestamp = Global.getSector().getClock().getTimestamp();
		giveTravel();
		AntebellumModPlugin.log.info("Antebellum: supply-fleet start " + describeSpawn());
		return null;
	}

	protected CampaignFleetAPI createFleet(MarketAPI source) {
		FleetParamsV3 params = new FleetParamsV3(
				source,
				source.getLocationInHyperspace(),
				factionId,
				null,
				FleetTypes.TRADE,
				COMBAT_FP,
				FREIGHTER_FP, 0f, 0f, 0f, 0f,
				0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		params.maxShipSize = 3;
		CampaignFleetAPI created = FleetFactoryV3.createFleet(params);
		if (created == null || created.isEmpty()) return null;
		created.setFaction(factionId, true);
		created.setNoAutoDespawn(Boolean.TRUE);
		created.setName(factionName(factionId) + " Supply Fleet");
		created.getMemoryWithoutUpdate().set(MEM_FLEET, true);
		created.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_TRADE_FLEET, true);
		created.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_SOURCE_MARKET, source.getId());
		source.getContainingLocation().spawnFleet(source.getPrimaryEntity(), 80f, 0f, created);
		return created;
	}

	protected String describeSpawn() {
		return factionName(factionId) + " supply fleet from " + sourceName() + " to " + destName()
				+ " (" + (int) spawnFP + " FP). The fleet is a trade fleet and delivers to a market owned by "
				+ factionName(factionId) + ".";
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
		if (landing) {
			if (SAWFleetDespawn.finished(fleet)) {
				done = true;
				return;
			}
			MarketAPI dest = market(destId);
			if (dest == null || dest.getPrimaryEntity() == null) {
				despawnFleet(fleet);
				done = true;
				return;
			}
			if (SAWFleetDespawn.needsLandingOrder(fleet, dest.getPrimaryEntity())) {
				SAWFleetDespawn.into(fleet, dest.getPrimaryEntity());
			}
			return;
		}
		if (fleetAlive(fleet) && !fleet.isEmpty()) {
			lastFP = fleet.getFleetPoints();
		}
		if (!fleetAlive(fleet) || fleet.isEmpty() || fleetLost()) {
			lose(fleetLost() ? "The supply fleet was heavily damaged." : "The supply fleet was destroyed.");
			return;
		}
		MarketAPI dest = market(destId);
		if (dest == null || dest.getPrimaryEntity() == null) {
			lose("The destination market disappeared.");
			return;
		}
		if (!factionId.equals(dest.getFactionId())) {
			lose("The destination is no longer owned by " + factionName(factionId) + ".");
			return;
		}
		noteArrival();
		if (orbiting) {
			if (Global.getSector().getClock().getElapsedDaysSince(orbitTimestamp) >= orbitDays) {
				deliver();
				return;
			}
			giveOrbit();
			return;
		}
		if (delivered()) {
			beginOrbit();
			return;
		}
		if (Global.getSector().getClock().getElapsedDaysSince(startTimestamp) >= TRAVEL_DAYS) {
			lose("The supply fleet did not deliver within 90 days.");
			return;
		}
		giveTravel();
	}

	protected void beginOrbit() {
		orbiting = true;
		orbitTimestamp = Global.getSector().getClock().getTimestamp();
		orbitDays = SAWCooldown.minDays(ORBIT_DAYS)
				+ (float) Math.random() * (SAWCooldown.maxDays(ORBIT_DAYS) - SAWCooldown.minDays(ORBIT_DAYS));
		String text = factionName(factionId) + " supply fleet delivered at " + destName()
				+ " and is unloading in orbit.";
		AntebellumModPlugin.log.info("Antebellum: supply-fleet landing " + text);
		giveOrbit();
	}

	protected void giveOrbit() {
		MarketAPI dest = market(destId);
		if (!fleetAlive(fleet) || dest == null || dest.getPrimaryEntity() == null) return;
		if (assignmentIs(FleetAssignment.ORBIT_PASSIVE, dest.getPrimaryEntity())) return;
		fleet.clearAssignments();
		fleet.addAssignment(FleetAssignment.ORBIT_PASSIVE, dest.getPrimaryEntity(), orbitDays + 1f,
				"unloading supplies at " + dest.getName());
	}

	protected void noteArrival() {
		if (arrived || !fleetAlive(fleet)) return;
		StarSystemAPI system = destSystem();
		if (system == null || fleet.getContainingLocation() != system) return;
		arrived = true;
		String text = factionName(factionId) + " supply fleet arrived in " + system.getName()
				+ " bound for " + destName() + ".";
		AntebellumModPlugin.log.info("Antebellum: supply-fleet arrival " + text);
	}

	protected boolean delivered() {
		MarketAPI dest = market(destId);
		if (!fleetAlive(fleet) || dest == null || dest.getPrimaryEntity() == null) return false;
		SectorEntityToken place = dest.getPrimaryEntity();
		if (fleet.getContainingLocation() != place.getContainingLocation()) return false;
		float reach = place.getRadius() + fleet.getRadius() + DELIVERY_MARGIN;
		return Misc.getDistance(fleet, place) <= reach;
	}

	protected void deliver() {
		if (outcomeLogged) return;
		outcomeLogged = true;
		String text = factionName(factionId) + " supply fleet finished unloading at " + destName() + ".";
		AntebellumModPlugin.log.info("Antebellum: supply-fleet departure " + text);
		MarketAPI dest = market(destId);
		landing = true;
		SAWFleetDespawn.into(fleet, dest != null ? dest.getPrimaryEntity() : null);
	}

	protected void lose(String reason) {
		if (outcomeLogged) return;
		outcomeLogged = true;
		if (reason != null && (reason.indexOf("destroyed") >= 0 || reason.indexOf("heavily damaged") >= 0)) {
			boolean destroyed = reason.indexOf("destroyed") >= 0;
			SAWWarScoreListener.scoreSupplyFleetLoss(fleet, factionId, spawnFP, lastFP, destroyed);
		}
		String text = factionName(factionId) + " supply fleet lost: " + reason;
		AntebellumModPlugin.log.info("Antebellum: supply-fleet loss " + text + SAWLog.in(destName()));
		MarketAPI dest = market(destId);
		if (fleetAlive(fleet) && dest != null && dest.getPrimaryEntity() != null
				&& fleet.getContainingLocation() == dest.getPrimaryEntity().getContainingLocation()) {
			landing = true;
			SAWFleetDespawn.into(fleet, dest.getPrimaryEntity());
			return;
		}
		despawnFleet(fleet);
		done = true;
	}

	protected void abortBecauseWarEnded() {
		if (done) return;
		if (!outcomeLogged) lose("War ended; supply fleet cancelled.");
		if (done) return;
		despawnFleet(fleet);
		done = true;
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
		SAWFleetDespawn.fade(candidate);
	}

	protected StarSystemAPI destSystem() {
		MarketAPI dest = market(destId);
		if (dest == null || dest.getContainingLocation() == null) return null;
		if (dest.getContainingLocation() instanceof StarSystemAPI) {
			return (StarSystemAPI) dest.getContainingLocation();
		}
		return null;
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
