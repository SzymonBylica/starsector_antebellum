package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.ai.CampaignFleetAIAPI;
import com.fs.starfarer.api.campaign.ai.FleetAssignmentDataAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3;
import com.fs.starfarer.api.impl.campaign.fleets.FleetParamsV3;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Second AI War mercenary raider. A fleet is created as the Persean League
 * or the Luddic Church from a world that faction still owns, so the hulls are local. The fleet
 * faction is then set to the Hegemony or Tri-Tachyon. The fleet travels to enemy space and hunts
 * hostile fleets there, patrolling when none are near. After 60 days in that system it returns
 * home and despawns.
 *
 * Scheduled raids use the wartime lean: Church hulls fight as the Hegemony, and League hulls
 * fight as Tri-Tachyon. Debug {@code AnteWarMercenary} can still pick the warring faction.
 *
 * Church worlds are often patrolled by the Knights of Ludd. This mission does not rewrite
 * Knights relations and does not keep the fleet clear of those patrols. A Church fleet set to
 * Tri-Tachyon can be engaged by Knights patrols, because the Knights stay hostile to
 * Tri-Tachyon and the war lock does not cover them. A Church fleet set to the Hegemony meets
 * Knights under the existing Knights and Hegemony standing.
 */
public class SAWMercenaryRaidMission implements EveryFrameScript {

	/** Medium-to-high combat fleet points. One value is rolled at spawn. */
	public static final float[] SIZE_FP = {110f, 140f, 170f, 200f};
	public static final float PREP_DAYS = SAWDisruptPlanetMission.PREP_DAYS;
	/** Two campaign months, matching the commerce-raid hunt. */
	public static final float RAID_DAYS = SAWCommerceRaidMission.HUNT_DAYS;
	public static final float RETURN_DAYS = SAWCommerceRaidMission.RETURN_DAYS;
	public static final float HUNT_RANGE = SAWCommerceRaidMission.HUNT_RANGE;
	public static final float STATION_CLEARANCE = SAWCommerceRaidMission.STATION_CLEARANCE;
	public static final float MOSTLY_DESTROYED_FRACTION = SAWDisruptPlanetMission.MOSTLY_DESTROYED_FRACTION;
	public static final int MAX_ACTIVE = 10;

	public static final String MEM_FLEET = "$ante_saw_mercenaryRaider";
	public static final String MEM_ACTIVE = "$ante_saw_mercenaryRaidActive";

	protected enum Phase {
		PREP,
		TRAVEL,
		RAID,
		RETURN,
		DONE,
	}

	protected String sourceId;
	protected String localFactionId;
	protected String warFactionId;
	protected String systemId;
	protected String systemName;
	protected float rolledFP;
	protected float spawnFP;
	protected CampaignFleetAPI raider;
	protected SectorEntityToken raidTarget;
	protected Phase phase = Phase.PREP;
	protected long startTimestamp;
	protected long raidTimestamp;
	protected long returnTimestamp;
	protected boolean done;
	protected boolean missingLogged;

	public static String spawn(String args) {
		if (!SecondAIWar.isActive()) {
			return spawnFailure("The Second AI War event is not running. Use AnteWarStart first.");
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			return spawnFailure(SAWCeasefire.BLOCK_MESSAGE);
		}
		if (activeCount() >= MAX_ACTIVE) {
			return spawnFailure("Ten mercenary raids are already active.");
		}
		ResolveResult resolved = resolve(args);
		if (!resolved.ok) return spawnFailure(resolved.error);

		SAWMercenaryRaidMission mission = new SAWMercenaryRaidMission();
		String error = mission.begin(resolved);
		if (error != null) return spawnFailure(error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	/**
	 * Scheduled spawn for one local faction. Church hulls fight as the Hegemony.
	 * League hulls fight as Tri-Tachyon. Source world and target system are random.
	 */
	public static String spawnForLocalFaction(String localFactionId) {
		if (!SecondAIWar.isActive()) {
			return spawnFailure("The Second AI War event is not running. Use AnteWarStart first.");
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			return spawnFailure(SAWCeasefire.BLOCK_MESSAGE);
		}
		if (activeCount() >= MAX_ACTIVE) {
			return spawnFailure("Ten mercenary raids are already active.");
		}
		String warFactionId = warFactionForLocal(localFactionId);
		if (warFactionId == null) {
			return spawnFailure("Scheduled mercenary raids need a League or Church source faction.");
		}
		Random random = new Random();
		MarketAPI source = pickSourceForFaction(random, localFactionId);
		if (source == null) {
			return spawnFailure("No " + localFactionName(localFactionId) + " world is available as a mercenary source.");
		}
		StarSystemAPI system = pickSystem(random, source, warFactionId);
		if (system == null) {
			return spawnFailure("No enemy star system is available for the mercenary raid.");
		}
		ResolveResult resolved = new ResolveResult();
		resolved.ok = true;
		resolved.sourceId = source.getId();
		resolved.warFactionId = warFactionId;
		resolved.systemId = system.getId();

		SAWMercenaryRaidMission mission = new SAWMercenaryRaidMission();
		String error = mission.begin(resolved);
		if (error != null) return spawnFailure(error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	public static String warFactionForLocal(String localFactionId) {
		if (Factions.LUDDIC_CHURCH.equals(localFactionId)) return Factions.HEGEMONY;
		if (Factions.PERSEAN.equals(localFactionId)) return Factions.TRITACHYON;
		return null;
	}

	public static boolean isActive() {
		return activeCount() > 0;
	}

	public static int activeCount() {
		int count = 0;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWMercenaryRaidMission && !script.isDone()) count++;
		}
		return count;
	}

	public static void abortAll() {
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(Global.getSector().getScripts());
		for (EveryFrameScript script : copy) {
			if (script instanceof SAWMercenaryRaidMission) {
				((SAWMercenaryRaidMission) script).abortBecauseWarEnded();
			}
		}
	}

	public static String describeOptions() {
		return "Source: a League or Church world that faction still owns, or random. "
				+ "Current sources: " + describeSources() + ". "
				+ "Faction: hegemony or tritachyon. Empty faction picks one at random. "
				+ "System: a star system with a world owned by the opposing warring faction, or random. "
				+ "The fleet is built with local hulls, then set to the warring faction. "
				+ "It travels to enemy space and hunts hostile fleets there for " + (int) RAID_DAYS
				+ " days, then returns home. Up to 10 mercenary raids can run at a time.";
	}

	protected static String describeSources() {
		List<MarketAPI> sources = localSources();
		if (sources.isEmpty()) return "none";
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < sources.size(); i++) {
			if (i > 0) sb.append(", ");
			MarketAPI market = sources.get(i);
			sb.append(market.getName()).append(" [").append(market.getId()).append("]");
		}
		return sb.toString();
	}

	protected static class ResolveResult {
		boolean ok;
		String error;
		String sourceId;
		String warFactionId;
		String systemId;
	}

	public static ResolveResult resolve(String args) {
		ResolveResult result = new ResolveResult();
		String raw = args == null ? "" : args.trim();
		Random random = new Random();
		String[] parts = raw.length() == 0 ? new String[0] : raw.split("\\s+");
		String sourceToken = null;
		String factionToken = null;
		String systemToken = null;
		for (int i = 0; i < parts.length; i++) {
			String token = parts[i];
			if ("random".equalsIgnoreCase(token) || "list".equalsIgnoreCase(token) || "help".equalsIgnoreCase(token)) {
				continue;
			}
			if (matchFaction(token) != null) {
				if (factionToken != null) {
					result.error = "Two warring factions were given.";
					return result;
				}
				factionToken = token;
				continue;
			}
			if (matchSource(token) != null) {
				if (sourceToken != null) {
					result.error = "Two source worlds were given.";
					return result;
				}
				sourceToken = token;
				continue;
			}
			if (matchSystem(token) != null) {
				if (systemToken != null) {
					result.error = "Two target systems were given.";
					return result;
				}
				systemToken = token;
				continue;
			}
			result.error = "\"" + token + "\" did not match a League or Church world, a warring faction, or a star system. "
					+ describeOptions();
			return result;
		}

		MarketAPI source = sourceToken == null ? pickSource(random) : matchSource(sourceToken);
		if (source == null) {
			result.error = sourceToken == null
					? "No League or Church world is available as a mercenary source."
					: "\"" + sourceToken + "\" is not a League or Church world that faction still owns.";
			return result;
		}
		result.sourceId = source.getId();
		result.warFactionId = factionToken == null
				? (random.nextBoolean() ? Factions.HEGEMONY : Factions.TRITACHYON)
				: matchFaction(factionToken);

		StarSystemAPI system = systemToken == null
				? pickSystem(random, source, result.warFactionId)
				: matchSystem(systemToken);
		if (system == null) {
			result.error = systemToken == null
					? "No enemy star system is available for the mercenary raid."
					: "\"" + systemToken + "\" did not match a star system.";
			return result;
		}
		if (!systemHasEnemyMarket(system, result.warFactionId)) {
			result.error = system.getName() + " is not enemy space for " + warFactionName(result.warFactionId) + ".";
			return result;
		}
		result.systemId = system.getId();
		result.ok = true;
		return result;
	}

	protected static String matchFaction(String token) {
		String norm = normalize(token);
		if ("hegemony".equals(norm) || "heg".equals(norm)) return Factions.HEGEMONY;
		if ("tritachyon".equals(norm) || "tri".equals(norm) || "tt".equals(norm)) return Factions.TRITACHYON;
		return null;
	}

	protected static MarketAPI matchSource(String token) {
		String norm = normalize(token);
		List<MarketAPI> sources = localSources();
		for (int i = 0; i < sources.size(); i++) {
			MarketAPI market = sources.get(i);
			if (norm.equals(normalize(market.getId())) || norm.equals(normalize(market.getName()))) {
				return market;
			}
		}
		return null;
	}

	protected static StarSystemAPI matchSystem(String token) {
		String norm = normalize(token);
		List<StarSystemAPI> systems = Global.getSector().getStarSystems();
		for (int i = 0; i < systems.size(); i++) {
			StarSystemAPI system = systems.get(i);
			if (system == null) continue;
			if (norm.equals(normalize(system.getId())) || norm.equals(normalize(system.getName()))
					|| norm.equals(normalize(system.getBaseName()))) {
				return system;
			}
		}
		return null;
	}

	protected static String normalize(String value) {
		if (value == null) return "";
		return value.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "");
	}

	protected static List<MarketAPI> localSources() {
		List<MarketAPI> result = new ArrayList<MarketAPI>();
		List<MarketAPI> markets = Global.getSector().getEconomy().getMarketsCopy();
		for (int i = 0; i < markets.size(); i++) {
			MarketAPI market = markets.get(i);
			if (market == null || market.isPlanetConditionMarketOnly()) continue;
			if (market.getPrimaryEntity() == null) continue;
			String factionId = market.getFactionId();
			if (Factions.PERSEAN.equals(factionId) || Factions.LUDDIC_CHURCH.equals(factionId)) {
				result.add(market);
			}
		}
		return result;
	}

	protected static MarketAPI pickSource(Random random) {
		List<MarketAPI> sources = localSources();
		if (sources.isEmpty()) return null;
		return sources.get(random.nextInt(sources.size()));
	}

	protected static MarketAPI pickSourceForFaction(Random random, String factionId) {
		List<MarketAPI> sources = new ArrayList<MarketAPI>();
		List<MarketAPI> all = localSources();
		for (int i = 0; i < all.size(); i++) {
			MarketAPI market = all.get(i);
			if (factionId != null && factionId.equals(market.getFactionId())) sources.add(market);
		}
		if (sources.isEmpty()) return null;
		return sources.get(random.nextInt(sources.size()));
	}

	protected static String localFactionName(String localFactionId) {
		if (Factions.LUDDIC_CHURCH.equals(localFactionId)) return "Church";
		if (Factions.PERSEAN.equals(localFactionId)) return "League";
		return localFactionId;
	}

	protected static StarSystemAPI pickSystem(Random random, MarketAPI source, String warFactionId) {
		List<StarSystemAPI> candidates = new ArrayList<StarSystemAPI>();
		List<StarSystemAPI> systems = Global.getSector().getStarSystems();
		String sourceSystemId = source != null && source.getStarSystem() != null ? source.getStarSystem().getId() : null;
		for (int i = 0; i < systems.size(); i++) {
			StarSystemAPI system = systems.get(i);
			if (system == null) continue;
			if (sourceSystemId != null && sourceSystemId.equals(system.getId())) continue;
			if (!systemHasEnemyMarket(system, warFactionId)) continue;
			candidates.add(system);
		}
		if (candidates.isEmpty()) {
			for (int i = 0; i < systems.size(); i++) {
				StarSystemAPI system = systems.get(i);
				if (system != null && systemHasEnemyMarket(system, warFactionId)) candidates.add(system);
			}
		}
		if (candidates.isEmpty()) return null;
		return candidates.get(random.nextInt(candidates.size()));
	}

	protected static boolean systemHasEnemyMarket(StarSystemAPI system, String warFactionId) {
		return enemyMarket(system, warFactionId) != null;
	}

	protected static MarketAPI enemyMarket(StarSystemAPI system, String warFactionId) {
		String enemyFactionId = opposingFaction(warFactionId);
		if (system == null || enemyFactionId == null) return null;
		List<MarketAPI> markets = Global.getSector().getEconomy().getMarketsCopy();
		for (int i = 0; i < markets.size(); i++) {
			MarketAPI market = markets.get(i);
			if (market == null || market.isPlanetConditionMarketOnly()) continue;
			if (market.getPrimaryEntity() == null) continue;
			if (market.getStarSystem() != system) continue;
			if (enemyFactionId.equals(market.getFactionId())) return market;
		}
		return null;
	}

	protected static String opposingFaction(String warFactionId) {
		if (Factions.HEGEMONY.equals(warFactionId)) return Factions.TRITACHYON;
		if (Factions.TRITACHYON.equals(warFactionId)) return Factions.HEGEMONY;
		return null;
	}

	protected static String warFactionName(String warFactionId) {
		if (Factions.TRITACHYON.equals(warFactionId)) return "Tri-Tachyon";
		return "Hegemony";
	}

	protected String begin(ResolveResult resolved) {
		sourceId = resolved.sourceId;
		warFactionId = resolved.warFactionId;
		systemId = resolved.systemId;
		MarketAPI source = market(sourceId);
		StarSystemAPI system = huntSystem();
		if (source == null || source.getPrimaryEntity() == null) return "Source world " + sourceId + " is missing.";
		localFactionId = source.getFactionId();
		if (!Factions.PERSEAN.equals(localFactionId) && !Factions.LUDDIC_CHURCH.equals(localFactionId)) {
			return source.getName() + " is not a League or Church world.";
		}
		if (system == null) return "Target system " + systemId + " is missing.";
		systemName = system.getName();
		raidTarget = raidEntity(system);
		if (raidTarget == null) return "Target system " + systemName + " has no enemy raid point.";

		rolledFP = rollSize();
		raider = createRaider(source, rolledFP);
		if (raider == null) return "Failed to create the mercenary raider at " + source.getName() + ".";
		spawnFP = Math.max(1f, raider.getFleetPoints());

		startTimestamp = Global.getSector().getClock().getTimestamp();
		givePrep();
		Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		String message = describeSpawn();
		AntebellumModPlugin.log.info("Antebellum: mercenary-raid start " + message);
		postMessage(message, false);
		return null;
	}

	public static float rollSize() {
		return SIZE_FP[new Random().nextInt(SIZE_FP.length)];
	}

	protected CampaignFleetAPI createRaider(MarketAPI source, float combatFP) {
		FleetParamsV3 params = new FleetParamsV3(
				source,
				source.getLocationInHyperspace(),
				localFactionId,
				null,
				FleetTypes.PATROL_LARGE,
				combatFP,
				0f, 0f, 0f, 0f, 0f,
				0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		params.withOfficers = true;
		CampaignFleetAPI fleet = FleetFactoryV3.createFleet(params);
		if (fleet == null) return null;
		fleet.setFaction(warFactionId, true);
		fleet.setNoAutoDespawn(Boolean.TRUE);
		fleet.setName(localFactionName() + " Mercenary Raider");
		fleet.getMemoryWithoutUpdate().set(MEM_FLEET, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_SOURCE_MARKET, source.getId());
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_WAR_FLEET, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_LOW_REP_IMPACT, true);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_FIGHT_TO_THE_LAST);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.DO_NOT_TRY_TO_AVOID_NEARBY_FLEETS);
		clearPlayerHostility(fleet);
		source.getContainingLocation().spawnFleet(source.getPrimaryEntity(), 80f, 0f, fleet);
		return fleet;
	}

	protected String describeSpawn() {
		return "Mercenary raid: " + localFactionName() + " hulls from " + sourceName()
				+ " fighting as " + warFactionName()
				+ " (" + (int) rolledFP + " combat FP, " + (int) spawnFP + " FP spawned) in " + systemName + ". "
				+ "The raider hunts hostile fleets in enemy space for " + (int) RAID_DAYS + " days, then returns home. "
				+ "Prep " + (int) PREP_DAYS + " days.";
	}

	protected void givePrep() {
		MarketAPI source = market(sourceId);
		if (source == null || !fleetAlive(raider)) return;
		float left = PREP_DAYS - Global.getSector().getClock().getElapsedDaysSince(startTimestamp);
		if (left < 0.2f) left = 0.2f;
		order(FleetAssignment.ORBIT_PASSIVE, source.getPrimaryEntity(), left, "preparing to raid");
	}

	protected void giveTravel() {
		if (!fleetAlive(raider) || raidTarget == null) return;
		order(FleetAssignment.GO_TO_LOCATION, raidTarget, 1000f, "traveling to raid " + systemName);
	}

	protected void giveRaid() {
		if (!fleetAlive(raider) || raidTarget == null) return;
		order(FleetAssignment.PATROL_SYSTEM, raidTarget, RAID_DAYS + 1f, "hunting hostile fleets in " + systemName);
	}

	protected void giveHunt(CampaignFleetAPI target) {
		if (!fleetAlive(raider) || target == null) return;
		order(FleetAssignment.INTERCEPT, target, 1f, "engaging a hostile fleet");
	}

	protected void giveReturn() {
		MarketAPI source = market(sourceId);
		if (!fleetAlive(raider)) {
			phase = Phase.DONE;
			return;
		}
		if (source == null || source.getPrimaryEntity() == null) {
			despawnFleet(raider);
			phase = Phase.DONE;
			return;
		}
		if (raider.getOrbit() != null) raider.setOrbit(null);
		order(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source.getPrimaryEntity(), 1000f,
				"returning to " + source.getName());
		raider.setNoAutoDespawn(Boolean.FALSE);
		if (returnTimestamp == 0L) returnTimestamp = Global.getSector().getClock().getTimestamp();
		phase = Phase.RETURN;
	}

	protected void order(FleetAssignment assignment, SectorEntityToken target, float days, String text) {
		if (!fleetAlive(raider) || assignment == null || target == null) return;
		if (assignmentIs(assignment, target)) return;
		clearPlanetOrbit(raider);
		raider.clearAssignments();
		raider.addAssignment(assignment, target, days, text);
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
		if (phase == Phase.RETURN) {
			tickReturn();
			maybeFinish();
			return;
		}
		if (!sourcePresent() || huntSystem() == null
				|| raidTarget == null || raidTarget.getContainingLocation() == null) {
			if (!missingLogged) {
				missingLogged = true;
				AntebellumModPlugin.log.info("Antebellum: mercenary-raid failure "
						+ (!sourcePresent()
								? "The source market disappeared."
								: "The raid system or raid point disappeared.")
						+ SAWLog.in(systemName));
			}
			giveReturn();
			maybeFinish();
			return;
		}
		if (!fleetAlive(raider) || raider.isEmpty() || raiderDamaged()) {
			AntebellumModPlugin.log.info("Antebellum: mercenary-raid failure "
					+ (raiderDamaged() ? "The mercenary raider was heavily damaged." : "The mercenary raider was destroyed.")
					+ SAWLog.in(systemName));
			giveReturn();
			maybeFinish();
			return;
		}

		keepStationClearance(raider);

		switch (phase) {
		case PREP:
			if (Global.getSector().getClock().getElapsedDaysSince(startTimestamp) >= PREP_DAYS) {
				phase = Phase.TRAVEL;
				giveTravel();
			} else if (needsOrder(FleetAssignment.ORBIT_PASSIVE, sourceEntity())) {
				givePrep();
			}
			break;
		case TRAVEL:
			if (arrived()) {
				phase = Phase.RAID;
				raidTimestamp = Global.getSector().getClock().getTimestamp();
				String arrived = "Mercenary raider arrived in " + systemName + ".";
				AntebellumModPlugin.log.info("Antebellum: mercenary-raid arrival " + arrived);
				postMessage(arrived, false);
				CampaignFleetAPI hostile = findHostile();
				if (hostile != null) giveHunt(hostile);
				else giveRaid();
			} else if (needsOrder(FleetAssignment.GO_TO_LOCATION, raidTarget)) {
				giveTravel();
			}
			break;
		case RAID:
			if (raider.getBattle() != null) break;
			if (!inRaidSystem()) {
				phase = Phase.TRAVEL;
				giveTravel();
				break;
			}
			if (Global.getSector().getClock().getElapsedDaysSince(raidTimestamp) >= RAID_DAYS) {
				giveReturn();
			} else {
				CampaignFleetAPI hostile = findHostile();
				if (hostile != null) {
					if (needsOrder(FleetAssignment.INTERCEPT, hostile)) giveHunt(hostile);
				} else if (needsOrder(FleetAssignment.PATROL_SYSTEM, raidTarget)) {
					giveRaid();
				}
			}
			break;
		default:
			break;
		}
		maybeFinish();
	}

	protected void tickReturn() {
		if (SAWFleetDespawn.finished(raider)) {
			finishRaid();
			return;
		}
		MarketAPI source = market(sourceId);
		if (returnTimestamp != 0L
				&& Global.getSector().getClock().getElapsedDaysSince(returnTimestamp) >= RETURN_DAYS) {
			AntebellumModPlugin.log.info("Antebellum: mercenary-raid return timed out; despawning the raider"
					+ SAWLog.in(systemName) + ".");
			despawnFleet(raider);
			finishRaid();
			return;
		}
		if (raider.getBattle() != null) return;
		if (source == null || source.getPrimaryEntity() == null) {
			despawnFleet(raider);
			finishRaid();
			return;
		}
		if (!assignmentIs(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source.getPrimaryEntity())) {
			giveReturn();
		}
	}

	protected void finishRaid() {
		phase = Phase.DONE;
		done = true;
		refreshActiveFlag();
		AntebellumModPlugin.log.info("Antebellum: mercenary-raid slot freed" + SAWLog.in(systemName) + ".");
	}

	protected void abortBecauseWarEnded() {
		if (done) return;
		AntebellumModPlugin.log.info("Antebellum: mercenary-raid failure War ended; mercenary raid cancelled"
				+ SAWLog.in(systemName) + ".");
		despawnFleet(raider);
		done = true;
		refreshActiveFlag();
	}

	protected void maybeFinish() {
		if (phase != Phase.DONE && phase != Phase.RETURN) return;
		if (phase == Phase.RETURN && fleetAlive(raider)) return;
		done = true;
		refreshActiveFlag();
	}

	protected static void refreshActiveFlag() {
		if (isActive()) Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		else Global.getSector().getMemoryWithoutUpdate().unset(MEM_ACTIVE);
	}

	protected boolean arrived() {
		if (!fleetAlive(raider) || raidTarget == null) return false;
		StarSystemAPI system = huntSystem();
		if (system == null || raider.getContainingLocation() != system) return false;
		float reach = raidTarget.getRadius() + raider.getRadius() + SAWDisruptPlanetMission.RAID_HOLD_MARGIN;
		return Misc.getDistance(raider, raidTarget) <= reach;
	}

	protected boolean inRaidSystem() {
		StarSystemAPI system = huntSystem();
		return fleetAlive(raider) && system != null && raider.getContainingLocation() == system;
	}

	protected boolean raiderDamaged() {
		if (!fleetAlive(raider) || spawnFP <= 0f) return false;
		return raider.getFleetPoints() <= spawnFP * MOSTLY_DESTROYED_FRACTION;
	}

	protected boolean needsOrder(FleetAssignment assignment, SectorEntityToken target) {
		if (!fleetAlive(raider) || raider.getBattle() != null) return false;
		return !assignmentIs(assignment, target);
	}

	protected boolean assignmentIs(FleetAssignment assignment, SectorEntityToken target) {
		if (!fleetAlive(raider)) return false;
		FleetAssignmentDataAPI current = raider.getCurrentAssignment();
		if (current == null || current.getAssignment() != assignment) return false;
		return target == null || current.getTarget() == target;
	}

	protected void clearPlanetOrbit(CampaignFleetAPI fleet) {
		if (fleet == null || fleet.getOrbit() == null) return;
		if (fleet.getCircularOrbitPeriod() <= 0f) return;
		fleet.setOrbit(null);
		if (fleet.getVelocity() != null) fleet.getVelocity().set(0f, 0f);
	}

	protected boolean fleetAlive(CampaignFleetAPI fleet) {
		return fleet != null && fleet.isAlive() && fleet.getContainingLocation() != null && !fleet.isDespawning();
	}

	protected void despawnFleet(CampaignFleetAPI fleet) {
		SAWFleetDespawn.fade(fleet);
	}

	protected void clearPlayerHostility(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_HOSTILE);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE);
	}

	protected StarSystemAPI huntSystem() {
		StarSystemAPI found = findSystem(systemId);
		if (found != null) return found;
		return findSystem(systemName);
	}

	protected static StarSystemAPI findSystem(String token) {
		if (token == null || token.length() == 0) return null;
		String norm = normalize(token);
		List<StarSystemAPI> systems = Global.getSector().getStarSystems();
		for (int i = 0; i < systems.size(); i++) {
			StarSystemAPI system = systems.get(i);
			if (system == null) continue;
			if (norm.equals(normalize(system.getId())) || norm.equals(normalize(system.getName()))
					|| norm.equals(normalize(system.getBaseName()))) {
				return system;
			}
		}
		return Global.getSector().getStarSystem(token);
	}

	protected SectorEntityToken raidEntity(StarSystemAPI system) {
		MarketAPI enemy = enemyMarket(system, warFactionId);
		if (enemy != null && enemy.getPrimaryEntity() != null) return enemy.getPrimaryEntity();
		return null;
	}

	/**
	 * Nearest hostile fleet in the same location. Trade fleets, war fleets, raiders, and other
	 * hostiles all count. Stations are skipped so a fight does not pull a station in. The player
	 * fleet is left to faction standing.
	 */
	protected CampaignFleetAPI findHostile() {
		if (!fleetAlive(raider) || raider.getContainingLocation() == null) return null;
		LocationAPI location = raider.getContainingLocation();
		CampaignFleetAPI best = null;
		float bestDist = HUNT_RANGE;
		List<CampaignFleetAPI> fleets = location.getFleets();
		if (fleets == null) return null;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI other = fleets.get(i);
			if (!fleetAlive(other) || other.isEmpty() || other.isPlayerFleet()) continue;
			if (other.isStationMode()) continue;
			if (other == raider) continue;
			if (!raider.isHostileTo(other)) continue;
			if (nearHostileStation(other)) continue;
			float dist = Misc.getDistance(raider, other);
			if (dist < bestDist) {
				bestDist = dist;
				best = other;
			}
		}
		return best;
	}

	protected void keepStationClearance(CampaignFleetAPI fleet) {
		if (!fleetAlive(fleet) || fleet.getAI() == null || fleet.getContainingLocation() == null) return;
		CampaignFleetAIAPI ai = fleet.getAI();
		List<CampaignFleetAPI> fleets = fleet.getContainingLocation().getFleets();
		if (fleets == null) return;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI other = fleets.get(i);
			if (other == null || other == fleet || !other.isStationMode()) continue;
			if (!fleet.isHostileTo(other)) continue;
			ai.doNotAttack(other, 1f);
		}
	}

	protected boolean nearHostileStation(CampaignFleetAPI fleet) {
		if (!fleetAlive(fleet) || fleet.getContainingLocation() == null || !fleetAlive(raider)) return false;
		List<CampaignFleetAPI> fleets = fleet.getContainingLocation().getFleets();
		if (fleets == null) return false;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI other = fleets.get(i);
			if (!fleetAlive(other) || !other.isStationMode()) continue;
			if (!raider.isHostileTo(other)) continue;
			if (Misc.getDistance(fleet, other) <= STATION_CLEARANCE) return true;
		}
		return false;
	}

	protected MarketAPI market(String id) {
		return Global.getSector().getEconomy().getMarket(id);
	}

	protected boolean sourcePresent() {
		MarketAPI source = market(sourceId);
		return source != null && source.getPrimaryEntity() != null;
	}

	protected SectorEntityToken sourceEntity() {
		MarketAPI source = market(sourceId);
		return source != null ? source.getPrimaryEntity() : null;
	}

	protected String sourceName() {
		MarketAPI source = market(sourceId);
		if (source != null && source.getName() != null) return source.getName();
		return sourceId;
	}

	protected String localFactionName() {
		return localFactionName(localFactionId);
	}

	protected String warFactionName() {
		return warFactionName(warFactionId);
	}

	protected void postMessage(String text, boolean negative) {
		MessageIntel intel = new MessageIntel(text, negative ? Misc.getNegativeHighlightColor() : Misc.getHighlightColor());
		intel.setIcon(Global.getSettings().getSpriteName("events", "ante_saw_balance"));
		Global.getSector().getIntelManager().addIntel(intel);
	}

	public static String spawnFailure(String reason) {
		String message = describeFailure(reason);
		AntebellumModPlugin.log.info("Antebellum: mercenary-raid failure " + message);
		return message;
	}

	public static String describeFailure(String reason) {
		return "Mercenary raid failed: " + reason;
	}
}
