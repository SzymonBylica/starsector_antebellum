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
 * Second AI War allied supply convoy. A Luddic Church or Persean League trade fleet
 * leaves an ally capital and delivers to the belligerent that currently draws
 * war-resource income from that world. Planets and stations both count.
 * A missing source, a source owned by another faction, or a destination that is
 * missing or no longer owned by the receiving faction is skipped or lost.
 *
 * The fleet belongs to the source faction. It is flagged {@code $isTradeFleet}, so
 * war scoring treats a destroyed or heavily damaged convoy as a trade fleet of the
 * receiving belligerent. Existing supply fleets use 20 combat and 40 freighter
 * fleet points. These convoys carry more combat escort than that, scaled by the
 * war-resource income of the source, and stay well below a battle force.
 */
public class SAWAlliedConvoyMission implements EveryFrameScript {

	public static final String[] SOURCES = {"gilead", "kazeron", "mazalot", "fikenhild"};
	public static final String[] SOURCE_NAMES = {"Gilead", "Kazeron", "Mazalot", "Fikenhild"};
	public static final String[] SOURCE_FACTIONS = {
			Factions.LUDDIC_CHURCH, Factions.PERSEAN, Factions.PERSEAN, Factions.PERSEAN};
	public static final String[] DESTINATIONS = {"chicomoztoc", "culann", "culann", "culann"};
	public static final String[] DESTINATION_NAMES = {"Chicomoztoc", "Culann", "Culann", "Culann"};
	public static final String[] BENEFICIARIES = {
			Factions.HEGEMONY, Factions.TRITACHYON, Factions.TRITACHYON, Factions.TRITACHYON};
	/** War-resource points the receiving faction currently gets from that source. Used only to scale fleet size. */
	public static final int[] INCOME = {2, 6, 3, 3};

	/**
	 * Existing supply fleets are 20 combat and 40 freighter fleet points.
	 * Gilead (+2) is the smallest allied convoy and still has more escort than that supply fleet.
	 * Mazalot and Fikenhild (+3) sit between Gilead and Kazeron. Kazeron (+6) is the largest.
	 * The largest convoy stays below the smallest battle force of 190 fleet points.
	 */
	public static final float[] COMBAT_FP = {30f, 55f, 40f, 40f};
	public static final float[] FREIGHTER_FP = {35f, 50f, 40f, 40f};

	public static final float TRAVEL_DAYS = SAWSupplyFleetMission.TRAVEL_DAYS;
	public static final float ORBIT_DAYS = SAWSupplyFleetMission.ORBIT_DAYS;
	public static final float DELIVERY_MARGIN = SAWSupplyFleetMission.DELIVERY_MARGIN;
	public static final float LOST_FRACTION = SAWSupplyFleetMission.LOST_FRACTION;
	public static final int MAX_ACTIVE = 4;

	public static final String MEM_FLEET = "$ante_saw_alliedConvoy";
	public static final String MEM_BENEFICIARY = "$ante_saw_alliedConvoyBeneficiary";

	protected String sourceFactionId;
	protected String beneficiaryId;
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
		if (isSourceActive(resolved.sourceId)) {
			return spawnFailure(sourceName(resolved.sourceId) + " already has an allied convoy.");
		}
		if (activeCount() >= MAX_ACTIVE) {
			return spawnFailure("Four allied convoys are already active.");
		}

		SAWAlliedConvoyMission mission = new SAWAlliedConvoyMission();
		String error = mission.begin(resolved);
		if (error != null) return spawnFailure(error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	public static int activeCount() {
		int count = 0;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWAlliedConvoyMission && !script.isDone()) count++;
		}
		return count;
	}

	public static boolean isSourceActive(String sourceId) {
		if (sourceId == null) return false;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof SAWAlliedConvoyMission) || script.isDone()) continue;
			if (sourceId.equals(((SAWAlliedConvoyMission) script).sourceId)) return true;
		}
		return false;
	}

	public static boolean sourceOwned(String sourceId) {
		int index = indexOfSource(sourceId);
		if (index < 0) return false;
		return ownedMarket(sourceId, SOURCE_FACTIONS[index]);
	}

	public static boolean destinationOwned(String sourceId) {
		int index = indexOfSource(sourceId);
		if (index < 0) return false;
		return ownedMarket(DESTINATIONS[index], BENEFICIARIES[index]);
	}

	public static void abortAll() {
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(Global.getSector().getScripts());
		for (int i = 0; i < copy.size(); i++) {
			EveryFrameScript script = copy.get(i);
			if (script instanceof SAWAlliedConvoyMission) {
				((SAWAlliedConvoyMission) script).abortBecauseWarEnded();
			}
		}
	}

	public static String describeOptions() {
		return "Sources: Gilead [gilead] to Chicomoztoc, Kazeron [kazeron] to Culann, "
				+ "Mazalot [mazalot] to Culann, Fikenhild [fikenhild] to Culann. "
				+ "A source must still be owned by the Luddic Church or the Persean League, "
				+ "and the destination must still be owned by the receiving faction. "
				+ "random picks a valid source. The war must be running.";
	}

	protected static class ResolveResult {
		boolean ok;
		String error;
		String sourceId;
	}

	public static ResolveResult resolve(String args) {
		ResolveResult result = new ResolveResult();
		String raw = args == null ? "" : args.trim();
		Random random = new Random();
		String[] parts = raw.length() == 0 ? new String[0] : raw.split("\\s+");
		if (parts.length == 0 || (parts.length == 1 && "random".equalsIgnoreCase(parts[0]))) {
			result.sourceId = pickValidSource(random);
			if (result.sourceId == null) {
				result.error = "No allied convoy source is currently available.";
				return result;
			}
			result.ok = true;
			return result;
		}
		if (parts.length > 1) {
			result.error = "Use a source, or random. " + describeOptions();
			return result;
		}
		String sourceId = matchSource(parts[0]);
		if (sourceId == null) {
			result.error = "\"" + parts[0] + "\" did not match an allied convoy source. " + describeOptions();
			return result;
		}
		result.sourceId = sourceId;
		result.ok = true;
		return result;
	}

	protected static String pickValidSource(Random random) {
		List<String> open = new ArrayList<String>();
		for (int i = 0; i < SOURCES.length; i++) {
			if (sourceOwned(SOURCES[i]) && destinationOwned(SOURCES[i]) && !isSourceActive(SOURCES[i])) {
				open.add(SOURCES[i]);
			}
		}
		if (open.isEmpty()) return null;
		return open.get(random.nextInt(open.size()));
	}

	protected static boolean ownedMarket(String id, String factionId) {
		MarketAPI market = market(id);
		return market != null && market.getPrimaryEntity() != null && factionId.equals(market.getFactionId())
				&& !market.isPlanetConditionMarketOnly();
	}

	protected static String matchSource(String token) {
		String norm = normalize(token);
		for (int i = 0; i < SOURCES.length; i++) {
			if (norm.equals(normalize(SOURCES[i])) || norm.equals(normalize(SOURCE_NAMES[i]))) return SOURCES[i];
		}
		return null;
	}

	protected static int indexOfSource(String sourceId) {
		if (sourceId == null) return -1;
		for (int i = 0; i < SOURCES.length; i++) {
			if (SOURCES[i].equals(sourceId)) return i;
		}
		return -1;
	}

	protected static String normalize(String value) {
		if (value == null) return "";
		return value.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "");
	}

	protected static String factionName(String factionId) {
		if (factionId == null) return "unknown faction";
		if (Global.getSector() != null && Global.getSector().getFaction(factionId) != null) {
			return Global.getSector().getFaction(factionId).getDisplayName();
		}
		if (Factions.LUDDIC_CHURCH.equals(factionId)) return "Luddic Church";
		if (Factions.PERSEAN.equals(factionId)) return "Persean League";
		if (Factions.TRITACHYON.equals(factionId)) return "Tri-Tachyon";
		if (Factions.HEGEMONY.equals(factionId)) return "Hegemony";
		return factionId;
	}

	protected String begin(ResolveResult resolved) {
		int index = indexOfSource(resolved.sourceId);
		if (index < 0) return "Source " + resolved.sourceId + " is not an allied convoy source.";
		sourceId = SOURCES[index];
		destId = DESTINATIONS[index];
		sourceFactionId = SOURCE_FACTIONS[index];
		beneficiaryId = BENEFICIARIES[index];
		MarketAPI source = market(sourceId);
		MarketAPI dest = market(destId);
		if (source == null || source.getPrimaryEntity() == null) return "Source world " + sourceId + " is missing.";
		if (!sourceFactionId.equals(source.getFactionId())) {
			return source.getName() + " is not owned by " + factionName(sourceFactionId) + ".";
		}
		if (source.isPlanetConditionMarketOnly()) return "Source " + sourceId + " is not a faction market.";
		if (dest == null || dest.getPrimaryEntity() == null) return "Destination " + destId + " is missing.";
		if (!beneficiaryId.equals(dest.getFactionId())) {
			return dest.getName() + " is not owned by " + factionName(beneficiaryId) + ".";
		}
		if (dest.isPlanetConditionMarketOnly()) return "Destination " + destId + " is not a faction market.";

		fleet = createFleet(source, index);
		if (fleet == null) return "Failed to create the allied convoy at " + source.getName() + ".";
		spawnFP = Math.max(1f, fleet.getFleetPoints());
		lastFP = spawnFP;
		startTimestamp = Global.getSector().getClock().getTimestamp();
		giveTravel();
		AntebellumModPlugin.log.info("Antebellum: allied-convoy start " + describeSpawn());
		return null;
	}

	protected CampaignFleetAPI createFleet(MarketAPI source, int index) {
		FleetParamsV3 params = new FleetParamsV3(
				source,
				source.getLocationInHyperspace(),
				sourceFactionId,
				null,
				FleetTypes.TRADE,
				COMBAT_FP[index],
				FREIGHTER_FP[index], 0f, 0f, 0f, 0f,
				0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		params.maxShipSize = 3;
		CampaignFleetAPI created = FleetFactoryV3.createFleet(params);
		if (created == null || created.isEmpty()) return null;
		created.setFaction(sourceFactionId, true);
		created.setNoAutoDespawn(Boolean.TRUE);
		created.setName(factionName(sourceFactionId) + " Allied Convoy");
		created.getMemoryWithoutUpdate().set(MEM_FLEET, true);
		created.getMemoryWithoutUpdate().set(MEM_BENEFICIARY, beneficiaryId);
		created.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_TRADE_FLEET, true);
		created.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_SOURCE_MARKET, source.getId());
		source.getContainingLocation().spawnFleet(source.getPrimaryEntity(), 80f, 0f, created);
		return created;
	}

	protected String describeSpawn() {
		return factionName(sourceFactionId) + " allied convoy from " + sourceName() + " to " + destName()
				+ " (" + (int) spawnFP + " FP). The fleet belongs to " + factionName(sourceFactionId)
				+ " and delivers to a market owned by " + factionName(beneficiaryId) + ".";
	}

	protected void giveTravel() {
		MarketAPI dest = market(destId);
		if (!fleetAlive(fleet) || dest == null || dest.getPrimaryEntity() == null) return;
		if (assignmentIs(FleetAssignment.GO_TO_LOCATION, dest.getPrimaryEntity())) return;
		fleet.clearAssignments();
		fleet.addAssignment(FleetAssignment.GO_TO_LOCATION, dest.getPrimaryEntity(), TRAVEL_DAYS,
				"carrying allied supplies to " + dest.getName());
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
			lose(fleetLost() ? "The allied convoy was heavily damaged." : "The allied convoy was destroyed.");
			return;
		}
		MarketAPI dest = market(destId);
		if (dest == null || dest.getPrimaryEntity() == null) {
			lose("The destination market disappeared.");
			return;
		}
		if (!beneficiaryId.equals(dest.getFactionId())) {
			lose("The destination is no longer owned by " + factionName(beneficiaryId) + ".");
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
			lose("The allied convoy did not deliver within 90 days.");
			return;
		}
		giveTravel();
	}

	protected void beginOrbit() {
		orbiting = true;
		orbitTimestamp = Global.getSector().getClock().getTimestamp();
		orbitDays = SAWCooldown.minDays(ORBIT_DAYS)
				+ (float) Math.random() * (SAWCooldown.maxDays(ORBIT_DAYS) - SAWCooldown.minDays(ORBIT_DAYS));
		String text = factionName(sourceFactionId) + " allied convoy delivered at " + destName()
				+ " and is unloading in orbit.";
		AntebellumModPlugin.log.info("Antebellum: allied-convoy landing " + text);
		giveOrbit();
	}

	protected void giveOrbit() {
		MarketAPI dest = market(destId);
		if (!fleetAlive(fleet) || dest == null || dest.getPrimaryEntity() == null) return;
		if (assignmentIs(FleetAssignment.ORBIT_PASSIVE, dest.getPrimaryEntity())) return;
		fleet.clearAssignments();
		fleet.addAssignment(FleetAssignment.ORBIT_PASSIVE, dest.getPrimaryEntity(), orbitDays + 1f,
				"unloading allied supplies at " + dest.getName());
	}

	protected void noteArrival() {
		if (arrived || !fleetAlive(fleet)) return;
		StarSystemAPI system = destSystem();
		if (system == null || fleet.getContainingLocation() != system) return;
		arrived = true;
		String text = factionName(sourceFactionId) + " allied convoy arrived in " + system.getName()
				+ " bound for " + destName() + ".";
		AntebellumModPlugin.log.info("Antebellum: allied-convoy arrival " + text);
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
		String text = factionName(sourceFactionId) + " allied convoy finished unloading at " + destName() + ".";
		AntebellumModPlugin.log.info("Antebellum: allied-convoy departure " + text);
		SAWWarResources.enableAllyIncome(sourceId);
		MarketAPI dest = market(destId);
		landing = true;
		SAWFleetDespawn.into(fleet, dest != null ? dest.getPrimaryEntity() : null);
	}

	protected void lose(String reason) {
		if (outcomeLogged) return;
		outcomeLogged = true;
		if (reason != null && (reason.indexOf("destroyed") >= 0 || reason.indexOf("heavily damaged") >= 0)) {
			boolean destroyed = reason.indexOf("destroyed") >= 0;
			SAWWarScoreListener.scoreAlliedConvoyLoss(fleet, beneficiaryId, spawnFP, lastFP, destroyed);
			SAWWarResources.disableAllyIncome(sourceId);
		}
		String text = factionName(sourceFactionId) + " allied convoy lost: " + reason;
		AntebellumModPlugin.log.info("Antebellum: allied-convoy loss " + text + SAWLog.in(destName()));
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
		if (!outcomeLogged) lose("War ended; allied convoy cancelled.");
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
		return sourceName(sourceId);
	}

	protected static String sourceName(String sourceId) {
		MarketAPI source = market(sourceId);
		if (source != null && source.getName() != null) return source.getName();
		int index = indexOfSource(sourceId);
		if (index >= 0) return SOURCE_NAMES[index];
		return sourceId;
	}

	protected String destName() {
		MarketAPI dest = market(destId);
		if (dest != null && dest.getName() != null) return dest.getName();
		return destId;
	}

	public static String spawnFailure(String reason) {
		String message = "Allied convoy failed: " + reason;
		AntebellumModPlugin.log.info("Antebellum: allied-convoy loss " + message);
		return message;
	}

	/** Beneficiary stored on a live allied convoy, or on a battle snapshot of that convoy. */
	public static String beneficiaryOf(CampaignFleetAPI fleet) {
		if (fleet == null) return null;
		String stored = beneficiaryFromMemory(fleet);
		if (stored != null) return stored;
		CampaignFleetAPI live = findFleetById(fleet.getId());
		if (live != null && live != fleet) return beneficiaryFromMemory(live);
		return null;
	}

	public static boolean isAlliedConvoy(CampaignFleetAPI fleet) {
		if (fleet == null) return false;
		if (fleet.getMemoryWithoutUpdate().getBoolean(MEM_FLEET)) return true;
		CampaignFleetAPI live = findFleetById(fleet.getId());
		return live != null && live != fleet
				&& live.getMemoryWithoutUpdate().getBoolean(MEM_FLEET);
	}

	protected static String beneficiaryFromMemory(CampaignFleetAPI fleet) {
		if (fleet == null || !fleet.getMemoryWithoutUpdate().getBoolean(MEM_FLEET)) return null;
		String stored = fleet.getMemoryWithoutUpdate().getString(MEM_BENEFICIARY);
		if (Factions.HEGEMONY.equals(stored) || Factions.TRITACHYON.equals(stored)) return stored;
		return null;
	}

	protected static CampaignFleetAPI findFleetById(String id) {
		if (id == null || Global.getSector() == null) return null;
		CampaignFleetAPI found = findFleetIn(Global.getSector().getHyperspace(), id);
		if (found != null) return found;
		java.util.List<StarSystemAPI> systems = Global.getSector().getStarSystems();
		if (systems == null) return null;
		for (int i = 0; i < systems.size(); i++) {
			found = findFleetIn(systems.get(i), id);
			if (found != null) return found;
		}
		return null;
	}

	protected static CampaignFleetAPI findFleetIn(com.fs.starfarer.api.campaign.LocationAPI location, String id) {
		if (location == null || id == null) return null;
		java.util.List<CampaignFleetAPI> fleets = location.getFleets();
		if (fleets == null) return null;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI fleet = fleets.get(i);
			if (fleet != null && id.equals(fleet.getId())) return fleet;
		}
		return null;
	}
}
