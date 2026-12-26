package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.ai.CampaignFleetAIAPI;
import com.fs.starfarer.api.campaign.ai.FleetAssignmentDataAPI;
import com.fs.starfarer.api.campaign.ai.ModularFleetAIAPI;
import com.fs.starfarer.api.campaign.ai.TacticalModulePlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.AbilityPlugin;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3;
import com.fs.starfarer.api.impl.campaign.fleets.FleetParamsV3;
import com.fs.starfarer.api.impl.campaign.ids.Abilities;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Second AI War commerce raid. A Tri-Tachyon force musters at Culann or Eochu Bres, travels to a
 * Hegemony trade system, waits near a jump point or in hyperspace, and hunts weaker Hegemony trade
 * fleets. Hostility is limited to trade fleets: the war already makes Tri-Tachyon hostile to the
 * Hegemony, so the mission marks the raider hostile to trade fleets and tells it not to attack
 * anything else. The fleet is not flagged to fight to the last, so the campaign AI can disengage
 * from a stronger fleet. Hegemony does not get this mission.
 *
 * Destroyed or heavily damaged Hegemony trade fleets are already scored by {@link SAWWarScoreListener}.
 * This mission logs success and failure and does not award a second balance amount.
 */
public class SAWCommerceRaidMission implements EveryFrameScript {

	public static final String[] SOURCES = {"culann", "eochu_bres"};
	public static final String[] SOURCE_NAMES = {"Culann", "Eochu Bres"};
	/** Absolute maximum, used by the debug command. */
	public static final int MAX_ACTIVE = 10;
	/** The 14-day scheduler stops starting raids at this count. */
	public static final int SCHEDULER_MAX_ACTIVE = 5;

	/** Capped at cruisers like a vanilla commerce raider. */
	public static final float[] SIZE_FP = {85f, 100f, 115f};
	public static final int MAX_SHIP_SIZE = 3;
	public static final float PREP_DAYS = SAWDisruptPlanetMission.PREP_DAYS;
	/** Two campaign months, using the mod's 30-day month. */
	public static final float HUNT_DAYS = 60f;
	public static final float RETURN_DAYS = 40f;
	public static final float HUNT_RANGE = 2500f;
	/** Patrol circles stay inside 500. Past this, a hunt with no trader returns to the jump. */
	public static final float JUMP_LEASH = 1500f;
	/** Stay outside station join range so a trader fight does not pull the station in. */
	public static final float STATION_CLEARANCE = 1000f;
	/** Vanilla disposable pirates count hostile patrols inside this range. */
	public static final float PATROL_AVOID_RANGE = 3000f;
	/** Re-pick the wait point on this interval, and at once when a stronger patrol is near. */
	public static final float WAIT_REPICK_DAYS = 1f;
	public static final float HYPER_ARRIVAL_RANGE = 1500f;
	public static final float MOSTLY_DESTROYED_FRACTION = SAWDisruptPlanetMission.MOSTLY_DESTROYED_FRACTION;

	public static final String MEM_FLEET = "$ante_saw_commerceRaider";
	public static final String MEM_ACTIVE = "$ante_saw_commerceRaidActive";

	protected enum Phase {
		PREP,
		TRAVEL,
		HUNT,
		RETURN,
		DONE,
	}

	protected String targetKey;
	protected String targetName;
	protected String systemId;
	protected String systemName;
	protected String sourceId;
	protected float rolledFP;
	protected float spawnFP;
	protected boolean waitInHyper;
	protected CampaignFleetAPI raider;
	protected SectorEntityToken waitTarget;
	protected Phase phase = Phase.PREP;
	protected long startTimestamp;
	protected long huntTimestamp;
	protected long returnTimestamp;
	protected long waitPickTimestamp;
	protected String lastLoggedHunt;
	protected boolean lastLeaving;
	protected boolean succeeded;
	protected boolean failed;
	protected boolean outcomeLogged;
	protected String outcome;
	protected boolean done;
	protected boolean inBattle;
	protected BattleAPI lastBattle;
	protected Map<String, Float> battleTraders = new LinkedHashMap<String, Float>();
	protected boolean lastFoughtPatrol;

	public static String spawn(String args) {
		if (!SecondAIWar.isActive()) {
			return spawnFailure("The Second AI War event is not running. Use AnteWarStart first.");
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			return spawnFailure(SAWCeasefire.BLOCK_MESSAGE);
		}
		if (activeCount() >= MAX_ACTIVE) {
			return spawnFailure("Ten commerce raids are already active.");
		}
		ResolveResult resolved = resolve(args);
		if (!resolved.ok) return spawnFailure(resolved.error);

		SAWCommerceRaidMission mission = new SAWCommerceRaidMission();
		String error = mission.begin(resolved);
		if (error != null) return spawnFailure(error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	public static boolean isActive() {
		return activeCount() > 0;
	}

	public static int activeCount() {
		int count = 0;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWCommerceRaidMission && !script.isDone()) count++;
		}
		return count;
	}

	public static void abortAll() {
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(Global.getSector().getScripts());
		for (EveryFrameScript script : copy) {
			if (script instanceof SAWCommerceRaidMission) {
				((SAWCommerceRaidMission) script).abortBecauseWarEnded();
			}
		}
	}

	public static String describeOptions() {
		return "Targets: " + SAWCommerceRaidTargets.describeTargets()
				+ ". Jangala matches the Corvus system. Chicomoztoc matches the Aztlan system. "
				+ "Yma is the system, not Yama. "
				+ "Sources: Culann [culann], Eochu Bres [eochu_bres]. "
				+ "random picks a weighted target and a source. "
				+ "Run the command again to start another raid, including to the same target. "
				+ "Up to 10 commerce raids can run at a time. Tri-Tachyon only.";
	}

	protected static class ResolveResult {
		boolean ok;
		String error;
		int targetIndex;
		String systemId;
		String systemName;
		String sourceId;
	}

	public static ResolveResult resolve(String args) {
		ResolveResult result = new ResolveResult();
		String raw = args == null ? "" : args.trim();
		if (raw.isEmpty()) {
			result.error = "No commerce target given. " + describeOptions();
			return result;
		}
		raw = raw.replaceAll("(?i)eochu\\s+bres", "eochu_bres");
		Random random = new Random();
		String rest = raw;
		if (raw.regionMatches(true, 0, "random", 0, 6) && (raw.length() == 6 || raw.charAt(6) == ' ')) {
			result.targetIndex = SAWCommerceRaidTargets.pickWeighted(random);
			rest = raw.length() == 6 ? "" : raw.substring(6).trim();
		} else {
			int[] found = new int[1];
			int matched = SAWCommerceRaidTargets.matchPrefix(raw, found);
			if (matched < 0) {
				result.error = "\"" + raw + "\" did not match a commerce target. " + describeOptions();
				return result;
			}
			result.targetIndex = found[0];
			rest = raw.substring(matched).trim();
		}
		result.systemId = SAWCommerceRaidTargets.SYSTEM_IDS[result.targetIndex];
		result.systemName = SAWCommerceRaidTargets.SYSTEM_NAMES[result.targetIndex];
		String[] parts = rest.length() == 0 ? new String[0] : rest.split("\\s+");
		String source = null;
		for (int i = 0; i < parts.length; i++) {
			String matched = matchSource(parts[i]);
			if (matched == null) {
				result.error = "\"" + parts[i] + "\" did not match Culann or Eochu Bres.";
				return result;
			}
			if (source != null) {
				result.error = "Two source worlds were given.";
				return result;
			}
			source = matched;
		}
		if (source == null) source = SOURCES[random.nextInt(SOURCES.length)];
		result.sourceId = source;
		result.ok = true;
		return result;
	}

	protected static String matchSource(String token) {
		String norm = normalize(token);
		if ("culann".equals(norm)) return "culann";
		if ("eochubres".equals(norm) || "eochu".equals(norm)) return "eochu_bres";
		return null;
	}

	protected static String normalize(String value) {
		if (value == null) return "";
		return value.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "");
	}

	protected String begin(ResolveResult resolved) {
		targetKey = SAWCommerceRaidTargets.KEYS[resolved.targetIndex];
		targetName = SAWCommerceRaidTargets.NAMES[resolved.targetIndex];
		systemId = resolved.systemId;
		systemName = resolved.systemName;
		sourceId = resolved.sourceId;
		StarSystemAPI system = huntSystem();
		MarketAPI source = market(sourceId);
		if (system == null) return "Hunt system " + systemName + " is missing.";
		if (source == null || source.getPrimaryEntity() == null) return "Source world " + sourceId + " is missing.";
		if (!Factions.TRITACHYON.equals(source.getFactionId())) {
			return source.getName() + " is not a Tri-Tachyon world.";
		}

		rolledFP = rollSize();
		raider = createRaider(source, rolledFP);
		if (raider == null) return "Failed to create the commerce raider at " + source.getName() + ".";
		spawnFP = Math.max(1f, raider.getFleetPoints());
		waitInHyper = SAWCommerceRaidTargets.SYSTEM_TARGET[resolved.targetIndex];
		waitTarget = SAWCommerceRaidTargets.waitEntity(resolved.targetIndex);
		if (waitTarget == null) {
			despawnFleet(raider);
			return "Commerce target " + targetName + " is missing.";
		}
		logHuntLocation();

		startTimestamp = Global.getSector().getClock().getTimestamp();
		givePrep();
		Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		String message = describeSpawn();
		AntebellumModPlugin.log.info("Antebellum: commerce-raid start " + message);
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
				Factions.TRITACHYON,
				null,
				FleetTypes.COMMERCE_RAIDERS,
				combatFP,
				0f, 0f, 0f, 0f, 0f,
				0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		params.withOfficers = true;
		params.maxShipSize = MAX_SHIP_SIZE;
		CampaignFleetAPI fleet = FleetFactoryV3.createFleet(params);
		if (fleet == null) return null;
		fleet.setFaction(Factions.TRITACHYON, true);
		fleet.setNoAutoDespawn(Boolean.TRUE);
		fleet.setName("Commerce Raider");
		fleet.getMemoryWithoutUpdate().set(MEM_FLEET, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_RAIDER, true);
		// Leave fight-to-the-last and fleet avoidance unset so a stronger fleet can be avoided.
		fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_FIGHT_TO_THE_LAST);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.DO_NOT_TRY_TO_AVOID_NEARBY_FLEETS);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_ALLOW_LONG_PURSUIT);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_PIRATE, true);
		hideTransponder(fleet);
		clearPlayerHostility(fleet);
		refreshHostility(fleet);
		source.getContainingLocation().spawnFleet(source.getPrimaryEntity(), 80f, 0f, fleet);
		return fleet;
	}

	protected String describeSpawn() {
		String label = targetName != null ? targetName : systemName;
		String wait = waitInHyper ? "patrol the hyperspace jump point near " + label : "wait around " + label + " in " + systemName;
		return "Commerce raid: Tri-Tachyon from " + sourceName() + " (" + (int) rolledFP + " combat FP, "
				+ (int) spawnFP + " FP spawned) hunting Hegemony trade at " + label + ". "
				+ "The raider will " + wait + " for 2 months. "
				+ "Prep " + (int) PREP_DAYS + " days. A destroyed Hegemony trade fleet is scored by the existing fleet-loss rule.";
	}

	protected void givePrep() {
		MarketAPI source = market(sourceId);
		if (source == null || !fleetAlive(raider)) return;
		float left = PREP_DAYS - Global.getSector().getClock().getElapsedDaysSince(startTimestamp);
		if (left < 0.2f) left = 0.2f;
		order(FleetAssignment.ORBIT_PASSIVE, source.getPrimaryEntity(), left, "preparing to raid Hegemony trade");
	}

	protected void giveTravel() {
		if (!fleetAlive(raider) || waitTarget == null) return;
		SectorEntityToken destination = travelTarget();
		if (destination == null) return;
		order(FleetAssignment.GO_TO_LOCATION, destination, 1000f, "traveling to raid Hegemony trade in " + systemName);
	}

	/**
	 * A jump-point raid first goes to the hyperspace entrance, then to the jump point inside the system.
	 * Ordering the in-system jump point from hyperspace can leave the fleet waiting outside.
	 */
	protected SectorEntityToken travelTarget() {
		if (waitInHyper || waitTarget == null) return waitTarget;
		StarSystemAPI system = huntSystem();
		if (system != null && raider.getContainingLocation() == system) return waitTarget;
		SectorEntityToken entrance = hyperEntrance(system, waitTarget);
		if (entrance == null) return waitTarget;
		if (raider.isInHyperspace() && Misc.getDistance(raider, entrance) <= HYPER_ARRIVAL_RANGE) return waitTarget;
		return entrance;
	}

	protected void giveWait() {
		if (!fleetAlive(raider) || waitTarget == null) return;
		if (waitInHyper) {
			order(FleetAssignment.PATROL_SYSTEM, waitTarget, HUNT_DAYS + 1f, "patrolling the hyperspace jump point near " + systemName);
		} else {
			order(FleetAssignment.PATROL_SYSTEM, waitTarget, HUNT_DAYS + 1f, "raiding Hegemony trade near a jump point");
		}
	}

	protected void giveIntercept(CampaignFleetAPI target) {
		if (!fleetAlive(raider) || target == null) return;
		order(FleetAssignment.INTERCEPT, target, 1f, "hunting a Hegemony trade fleet");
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
		repairJumpTarget();
		if (phase == Phase.RETURN) {
			tickReturn();
			maybeFinish();
			return;
		}
		if (!sourcePresent() || huntSystem() == null) {
			fail(!sourcePresent()
					? "The source market disappeared."
					: "The hunt system disappeared.");
			giveReturn();
			maybeFinish();
			return;
		}

		noteBattle();
		if (succeeded) {
			giveReturn();
			maybeFinish();
			return;
		}
		if (!fleetAlive(raider) || raider.isEmpty() || raiderDamaged()) {
			fail(raiderLossReason());
			giveReturn();
			maybeFinish();
			return;
		}

		refreshHostility(raider);
		hideTransponder(raider);
		limitTargetsToTradeFleets(raider);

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
				boolean firstArrival = huntTimestamp == 0L;
				phase = Phase.HUNT;
				if (firstArrival) {
					huntTimestamp = Global.getSector().getClock().getTimestamp();
					String arrived = "Commerce raider arrived to hunt Hegemony trade " + huntLocationName() + ".";
					AntebellumModPlugin.log.info("Antebellum: commerce-raid arrival " + arrived);
					postMessage(arrived, false);
				}
				giveWait();
			} else if (needsOrder(FleetAssignment.GO_TO_LOCATION, travelTarget())) {
				giveTravel();
			}
			break;
		case HUNT:
			if (raider.getBattle() != null) break;
			updateWaitPoint();
			if (!waitInHyper && !inHuntSystem()) {
				phase = Phase.TRAVEL;
				giveTravel();
				break;
			}
			if (waitInHyper && fleetAlive(raider) && !raider.isInHyperspace()) {
				phase = Phase.TRAVEL;
				giveTravel();
				break;
			}
			if (Global.getSector().getClock().getElapsedDaysSince(huntTimestamp) >= HUNT_DAYS) {
				fail("No Hegemony trade fleet was destroyed or heavily damaged.");
				giveReturn();
			} else {
				CampaignFleetAPI prey = findPrey();
				if (prey != null) {
					if (needsOrder(FleetAssignment.INTERCEPT, prey)) giveIntercept(prey);
				} else if (waitTarget != null && raider.getContainingLocation() != waitTarget.getContainingLocation()) {
					if (needsOrder(FleetAssignment.GO_TO_LOCATION, travelTarget())) giveTravel();
				} else if (waitTarget != null && Misc.getDistance(raider, waitTarget) > JUMP_LEASH) {
					if (needsOrder(FleetAssignment.GO_TO_LOCATION, waitTarget)) giveTravel();
				} else if (needsOrder(FleetAssignment.PATROL_SYSTEM, waitTarget)) {
					giveWait();
				}
			}
			break;
		default:
			break;
		}
		maybeFinish();
	}

	protected void noteBattle() {
		if (fleetAlive(raider)) {
			BattleAPI battle = raider.getBattle();
			if (battle != null) {
				inBattle = true;
				lastBattle = battle;
				if (battleHasPatrol(battle)) lastFoughtPatrol = true;
				recordBattleTraders(battle.getSnapshotBothSides(), true);
				recordBattleTraders(battle.getBothSides(), false);
				return;
			}
		}
		if (!inBattle) return;
		inBattle = false;
		if (battleHasPatrol(lastBattle)) lastFoughtPatrol = true;
		String hit = damagedTraderFromBattle(lastBattle);
		String hitName = traderNameFromBattle(lastBattle, hit);
		lastBattle = null;
		battleTraders.clear();
		if (hit != null) succeed(hit, hitName);
	}

	protected void recordBattleTraders(List<CampaignFleetAPI> fleets, boolean snapshot) {
		if (fleets == null) return;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI other = fleets.get(i);
			if (other == null || other == raider || other.isPlayerFleet()) continue;
			if (!isHegemonyTrader(other)) continue;
			String id = other.getId();
			if (id == null || battleTraders.containsKey(id)) continue;
			float points = snapshot ? snapshotPoints(other) : other.getFleetPoints();
			battleTraders.put(id, Float.valueOf(Math.max(1f, points)));
		}
	}

	protected String damagedTraderFromBattle(BattleAPI battle) {
		boolean sawSnapshot = false;
		if (battle != null) {
			List<CampaignFleetAPI> snapshots = battle.getSnapshotBothSides();
			if (snapshots != null && !snapshots.isEmpty()) {
				sawSnapshot = true;
				for (int i = 0; i < snapshots.size(); i++) {
					CampaignFleetAPI snapshot = snapshots.get(i);
					if (snapshot == null || snapshot.isPlayerFleet()) continue;
					if (!isHegemonyTrader(snapshot)) continue;
					if (traderWasLost(snapshot)) return snapshot.getId();
				}
			}
		}
		if (sawSnapshot) return null;
		for (Map.Entry<String, Float> entry : battleTraders.entrySet()) {
			CampaignFleetAPI trader = findFleetById(entry.getKey());
			float before = entry.getValue().floatValue();
			if (trader == null || trader.isEmpty()) return entry.getKey();
			if (trader.getFleetPoints() <= before * MOSTLY_DESTROYED_FRACTION) return entry.getKey();
		}
		return null;
	}

	protected boolean traderWasLost(CampaignFleetAPI snapshot) {
		float before = snapshotPoints(snapshot);
		float remaining = currentPoints(snapshot);
		if (before <= 0f) return false;
		boolean destroyed = remaining <= 0f || snapshot.getFleetData().getMembersListCopy().isEmpty();
		boolean heavilyDamaged = remaining <= before * MOSTLY_DESTROYED_FRACTION;
		return destroyed || heavilyDamaged;
	}

	protected float snapshotPoints(CampaignFleetAPI snapshot) {
		float fp = 0f;
		List<FleetMemberAPI> members = snapshot.getFleetData().getSnapshot();
		if (members == null || members.isEmpty()) return snapshot.getFleetPoints();
		for (int i = 0; i < members.size(); i++) {
			FleetMemberAPI member = members.get(i);
			if (member != null) fp += member.getFleetPointCost();
		}
		return fp;
	}

	protected float currentPoints(CampaignFleetAPI snapshot) {
		float fp = 0f;
		List<FleetMemberAPI> members = snapshot.getFleetData().getMembersListCopy();
		if (members == null) return 0f;
		for (int i = 0; i < members.size(); i++) {
			FleetMemberAPI member = members.get(i);
			if (member != null) fp += member.getFleetPointCost();
		}
		return fp;
	}

	protected CampaignFleetAPI findFleetById(String id) {
		if (id == null) return null;
		CampaignFleetAPI found = findFleetIn(Global.getSector().getHyperspace(), id);
		if (found != null) return found;
		List<StarSystemAPI> systems = Global.getSector().getStarSystems();
		for (int i = 0; i < systems.size(); i++) {
			found = findFleetIn(systems.get(i), id);
			if (found != null) return found;
		}
		return null;
	}

	protected CampaignFleetAPI findFleetIn(LocationAPI location, String id) {
		if (location == null) return null;
		List<CampaignFleetAPI> fleets = location.getFleets();
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI fleet = fleets.get(i);
			if (fleet != null && id.equals(fleet.getId())) return fleet;
		}
		return null;
	}

	protected CampaignFleetAPI findPrey() {
		if (!fleetAlive(raider) || raider.getContainingLocation() == null) return null;
		LocationAPI location = raider.getContainingLocation();
		CampaignFleetAPI best = null;
		float bestDist = HUNT_RANGE;
		List<CampaignFleetAPI> fleets = location.getFleets();
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI other = fleets.get(i);
			if (!fleetAlive(other) || other.isEmpty() || other.isPlayerFleet()) continue;
			if (other.isStationMode()) continue;
			if (!isHegemonyTrader(other)) continue;
			if (nearHostileStation(other)) continue;
			if (other.getFleetPoints() >= raider.getFleetPoints()) continue;
			float dist = Misc.getDistance(raider, other);
			if (dist < bestDist) {
				bestDist = dist;
				best = other;
			}
		}
		return best;
	}

	protected boolean isHegemonyTrader(CampaignFleetAPI fleet) {
		if (fleet == null || fleet.getFaction() == null) return false;
		if (!Factions.HEGEMONY.equals(fleet.getFaction().getId())) return false;
		return Misc.isTrader(fleet) || fleet.getMemoryWithoutUpdate().getBoolean(MemFlags.MEMORY_KEY_TRADE_FLEET);
	}

	protected void updateWaitPoint() {
		if (!fleetAlive(raider) || phase != Phase.HUNT) return;
		boolean leaving = strongerPatrolNear(raider) || strongerPatrolNear(waitTarget);
		boolean due = waitPickTimestamp == 0L
				|| Global.getSector().getClock().getElapsedDaysSince(waitPickTimestamp) >= WAIT_REPICK_DAYS;
		boolean leaveNow = leaving && !lastLeaving;
		lastLeaving = leaving;
		if (!leaveNow && !due) return;
		waitPickTimestamp = Global.getSector().getClock().getTimestamp();
		SectorEntityToken next = chooseWaitPoint(leaving);
		if (next == null || next == waitTarget) return;
		waitTarget = next;
		waitInHyper = next.isInHyperspace();
		logHuntLocation();
	}

	/**
	 * One line when the hunt wait is first picked or later changes.
	 * Hyperspace hunts name the nearby point. In-system hunts name the jump and the system.
	 */
	protected void logHuntLocation() {
		String hunt = huntLocationName();
		if (hunt.equals(lastLoggedHunt)) return;
		lastLoggedHunt = hunt;
		AntebellumModPlugin.log.info("Antebellum: commerce-raid hunt " + hunt + ".");
	}

	protected String huntLocationName() {
		String system = systemName != null && systemName.length() > 0 ? systemName : "unknown";
		if (waitInHyper) return "in the hyperspace around " + system + " system";
		return "near " + waitName(waitTarget) + " in " + system + " system";
	}

	/**
	 * Fringe jump points only. Stars and gas giants are jump points in this game, and
	 * patrolling a star sends the fleet inward toward markets such as Jangala.
	 * A daily re-pick stays on the current side of the jump. Leaving a stronger patrol
	 * may cross to the other side.
	 */
	protected List<SectorEntityToken> waitCandidates(boolean hyper, boolean includeOtherSide) {
		List<SectorEntityToken> candidates = new ArrayList<SectorEntityToken>();
		StarSystemAPI system = huntSystem();
		if (system == null) return candidates;
		if (!hyper || includeOtherSide) addInSystemJumps(candidates, system);
		if (hyper || includeOtherSide) addHyperspaceJumps(candidates, system);
		if (candidates.isEmpty()) {
			SectorEntityToken fallback = hyper ? SAWCommerceRaidTargets.hyperJump(system) : waitTarget;
			if (fallback != null) candidates.add(fallback);
		}
		return candidates;
	}

	protected void addInSystemJumps(List<SectorEntityToken> candidates, StarSystemAPI system) {
		List<SectorEntityToken> jumps = system.getJumpPoints();
		if (jumps == null) return;
		for (int i = 0; i < jumps.size(); i++) {
			SectorEntityToken jump = jumps.get(i);
			if (inSystemJump(system, jump)) candidates.add(jump);
		}
	}

	protected void addHyperspaceJumps(List<SectorEntityToken> candidates, StarSystemAPI system) {
		LocationAPI hyper = Global.getSector().getHyperspace();
		if (hyper == null) return;
		List<SectorEntityToken> hyperJumps = hyper.getJumpPoints();
		if (hyperJumps == null) return;
		for (int i = 0; i < hyperJumps.size(); i++) {
			SectorEntityToken jump = hyperJumps.get(i);
			if (!isFringeJump(jump)) continue;
			if (((JumpPointAPI) jump).getDestinationStarSystem() == system) candidates.add(jump);
		}
	}

	protected SectorEntityToken chooseWaitPoint(boolean leaving) {
		List<SectorEntityToken> sameSide = waitCandidates(waitInHyper, false);
		if (leaving) {
			SectorEntityToken away = weightedWaitPick(sameSide, true, waitTarget);
			if (away != null) return away;
			SectorEntityToken safer = weightedWaitPick(sameSide, true, null);
			if (safer != null) return safer;
			List<SectorEntityToken> eitherSide = waitCandidates(waitInHyper, true);
			SectorEntityToken crossed = weightedWaitPick(eitherSide, true, waitTarget);
			if (crossed != null) return crossed;
		}
		SectorEntityToken picked = weightedWaitPick(sameSide, false, null);
		return picked != null ? picked : waitTarget;
	}

	protected SectorEntityToken chooseWaitTarget(StarSystemAPI system) {
		return chooseWaitPoint(false);
	}

	/** Vanilla pirate wait weight: 5 / (hostile patrols within 3000 * 10 + 1). */
	protected SectorEntityToken weightedWaitPick(List<SectorEntityToken> candidates, boolean avoidStronger,
			SectorEntityToken exclude) {
		if (candidates == null || candidates.isEmpty()) return null;
		float[] weights = new float[candidates.size()];
		float total = 0f;
		for (int i = 0; i < candidates.size(); i++) {
			SectorEntityToken candidate = candidates.get(i);
			if (candidate == null || candidate == exclude) continue;
			if (avoidStronger && strongerPatrolNear(candidate)) continue;
			float weight = 5f / (hostilePatrolsNear(candidate) * 10f + 1f);
			weights[i] = weight;
			total += weight;
		}
		if (total <= 0f) return null;
		float roll = new Random().nextFloat() * total;
		SectorEntityToken last = null;
		for (int i = 0; i < candidates.size(); i++) {
			if (weights[i] <= 0f) continue;
			last = candidates.get(i);
			roll -= weights[i];
			if (roll <= 0f) return last;
		}
		return last;
	}

	protected String waitName(SectorEntityToken wait) {
		if (wait == null) return "unknown wait";
		if (wait.getName() != null && wait.getName().length() > 0) return wait.getName();
		return wait.getId() != null ? wait.getId() : "unknown wait";
	}

	protected boolean inSystemJump(StarSystemAPI system, SectorEntityToken jump) {
		if (system == null || jump == null) return false;
		if (jump.getContainingLocation() != system) return false;
		if (jump.isInHyperspace()) return false;
		return isFringeJump(jump);
	}

	/** A usable jump point. Star and gas-giant anchors are not raid waits. */
	protected boolean isFringeJump(SectorEntityToken jump) {
		if (!(jump instanceof JumpPointAPI)) return false;
		JumpPointAPI point = (JumpPointAPI) jump;
		return !point.isStarAnchor() && !point.isGasGiantAnchor();
	}

	protected SectorEntityToken hyperEntrance(StarSystemAPI system, SectorEntityToken jump) {
		if (jump instanceof JumpPointAPI) {
			List<JumpPointAPI.JumpDestination> destinations = ((JumpPointAPI) jump).getDestinations();
			if (destinations != null) {
				for (int i = 0; i < destinations.size(); i++) {
					JumpPointAPI.JumpDestination destination = destinations.get(i);
					if (destination == null || destination.getDestination() == null) continue;
					SectorEntityToken target = destination.getDestination();
					if (target.isInHyperspace()) return target;
				}
			}
		}
		if (system == null) return null;
		LocationAPI hyper = Global.getSector().getHyperspace();
		if (hyper == null) return system.getHyperspaceAnchor();
		List<SectorEntityToken> jumps = hyper.getJumpPoints();
		if (jumps != null) {
			for (int i = 0; i < jumps.size(); i++) {
				SectorEntityToken candidate = jumps.get(i);
				if (!(candidate instanceof JumpPointAPI)) continue;
				if (((JumpPointAPI) candidate).getDestinationStarSystem() == system) return candidate;
			}
		}
		return system.getHyperspaceAnchor();
	}

	protected boolean inHuntSystem() {
		StarSystemAPI system = huntSystem();
		return fleetAlive(raider) && system != null && raider.getContainingLocation() == system;
	}

	protected void repairJumpTarget() {
		if (phase == Phase.RETURN || phase == Phase.DONE) return;
		if (waitTarget != null && waitStillValid()) return;
		if (targetKey == null) {
			if (waitInHyper) return;
			StarSystemAPI system = huntSystem();
			if (system == null || inSystemJump(system, waitTarget)) return;
			SectorEntityToken replacement = chooseWaitTarget(system);
			if (replacement != null) {
				waitTarget = replacement;
				logHuntLocation();
			}
			return;
		}
		int index = SAWCommerceRaidTargets.findTarget(targetKey);
		if (index < 0) return;
		SectorEntityToken replacement = SAWCommerceRaidTargets.waitEntity(index);
		if (replacement != null) waitTarget = replacement;
		waitInHyper = SAWCommerceRaidTargets.SYSTEM_TARGET[index];
		logHuntLocation();
	}

	protected boolean waitStillValid() {
		if (waitTarget == null || waitTarget.getContainingLocation() == null) return false;
		if (waitInHyper) return waitTarget.isInHyperspace() && isFringeJump(waitTarget);
		return inSystemJump(huntSystem(), waitTarget);
	}

	protected int hostilePatrolsNear(SectorEntityToken place) {
		int count = 0;
		if (place == null || place.getContainingLocation() == null) return 0;
		List<CampaignFleetAPI> fleets = place.getContainingLocation().getFleets();
		if (fleets == null) return 0;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI fleet = fleets.get(i);
			if (!fleetAlive(fleet) || !Misc.isPatrol(fleet)) continue;
			if (raider != null && !raider.isHostileTo(fleet)) continue;
			if (Misc.getDistance(fleet, place) > PATROL_AVOID_RANGE) continue;
			count++;
		}
		return count;
	}

	protected boolean strongerPatrolNear(SectorEntityToken place) {
		if (place == null || place.getContainingLocation() == null || !fleetAlive(raider)) return false;
		List<CampaignFleetAPI> fleets = place.getContainingLocation().getFleets();
		if (fleets == null) return false;
		float raiderFP = raider.getFleetPoints();
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI fleet = fleets.get(i);
			if (!fleetAlive(fleet) || fleet == raider || !Misc.isPatrol(fleet)) continue;
			if (!raider.isHostileTo(fleet)) continue;
			if (fleet.getFleetPoints() <= raiderFP) continue;
			if (Misc.getDistance(fleet, place) > PATROL_AVOID_RANGE) continue;
			return true;
		}
		return false;
	}

	protected boolean arrived() {
		if (!fleetAlive(raider) || waitTarget == null) return false;
		if (waitInHyper) {
			if (!raider.isInHyperspace()) return false;
			return Misc.getDistance(raider, waitTarget) <= HYPER_ARRIVAL_RANGE;
		}
		StarSystemAPI system = huntSystem();
		if (system == null || raider.getContainingLocation() != system) return false;
		float reach = waitTarget.getRadius() + raider.getRadius() + SAWDisruptPlanetMission.RAID_HOLD_MARGIN;
		return Misc.getDistance(raider, waitTarget) <= reach;
	}

	protected boolean raiderDamaged() {
		if (!fleetAlive(raider) || spawnFP <= 0f) return false;
		return raider.getFleetPoints() <= spawnFP * MOSTLY_DESTROYED_FRACTION;
	}

	protected void succeed(String traderId) {
		succeed(traderId, null);
	}

	protected void succeed(String traderId, String traderName) {
		if (outcomeLogged) return;
		succeeded = true;
		failed = false;
		outcomeLogged = true;
		String killed = traderName != null && traderName.length() > 0 ? traderName : "a Hegemony trade fleet";
		outcome = "Commerce raid succeeded in " + systemName + ": killed trade fleet " + killed + ".";
		AntebellumModPlugin.log.info("Antebellum: commerce-raid success " + outcome
				+ " Fleet-loss scoring already awards that trade loss. No extra mission points.");
		postMessage(outcome, false);
	}

	protected void fail(String reason) {
		if (outcomeLogged) return;
		failed = true;
		succeeded = false;
		outcomeLogged = true;
		outcome = describeFailure(reason);
		AntebellumModPlugin.log.info("Antebellum: commerce-raid failure " + outcome + SAWLog.in(systemName));
		postMessage(outcome, true);
	}

	protected String raiderLossReason() {
		boolean damaged = raiderDamaged();
		if (lastFoughtPatrol || currentBattleHasPatrol()) {
			return damaged
					? "The commerce raider died to a patrol and was heavily damaged."
					: "The commerce raider died to a patrol.";
		}
		return damaged ? "The commerce raider was heavily damaged." : "The commerce raider was destroyed.";
	}

	protected boolean currentBattleHasPatrol() {
		if (raider != null && raider.getBattle() != null) return battleHasPatrol(raider.getBattle());
		return battleHasPatrol(lastBattle);
	}

	protected boolean battleHasPatrol(BattleAPI battle) {
		if (battle == null) return false;
		if (sideHasPatrol(battle.getSnapshotBothSides())) return true;
		return sideHasPatrol(battle.getBothSides());
	}

	protected boolean sideHasPatrol(List fleets) {
		if (fleets == null) return false;
		for (int i = 0; i < fleets.size(); i++) {
			Object raw = fleets.get(i);
			if (!(raw instanceof CampaignFleetAPI)) continue;
			CampaignFleetAPI fleet = (CampaignFleetAPI) raw;
			if (fleet == raider) continue;
			if (isPatrolFleet(fleet)) return true;
		}
		return false;
	}

	protected boolean isPatrolFleet(CampaignFleetAPI fleet) {
		if (fleet == null) return false;
		if (Misc.isPatrol(fleet)) return true;
		if (fleet.getMemoryWithoutUpdate() == null) return false;
		if (fleet.getMemoryWithoutUpdate().getBoolean(MemFlags.MEMORY_KEY_PATROL_FLEET)) return true;
		return fleet.getMemoryWithoutUpdate().getBoolean(SAWAntiRaiderPatrolMission.MEM_FLEET);
	}

	protected String traderNameFromBattle(BattleAPI battle, String traderId) {
		if (traderId == null) return null;
		CampaignFleetAPI live = findFleetById(traderId);
		if (live != null && live.getName() != null && live.getName().length() > 0) return live.getName();
		if (battle == null) return null;
		String named = traderNameIn(battle.getSnapshotBothSides(), traderId);
		if (named != null) return named;
		return traderNameIn(battle.getBothSides(), traderId);
	}

	protected String traderNameIn(List fleets, String traderId) {
		if (fleets == null || traderId == null) return null;
		for (int i = 0; i < fleets.size(); i++) {
			Object raw = fleets.get(i);
			if (!(raw instanceof CampaignFleetAPI)) continue;
			CampaignFleetAPI fleet = (CampaignFleetAPI) raw;
			if (!traderId.equals(fleet.getId())) continue;
			if (fleet.getName() != null && fleet.getName().length() > 0) return fleet.getName();
		}
		return null;
	}

	protected void tickReturn() {
		if (SAWFleetDespawn.finished(raider)) {
			finishRaid();
			return;
		}
		MarketAPI source = market(sourceId);
		if (returnTimestamp != 0L
				&& Global.getSector().getClock().getElapsedDaysSince(returnTimestamp) >= RETURN_DAYS) {
			AntebellumModPlugin.log.info("Antebellum: commerce-raid return timed out; despawning the raider"
					+ SAWLog.in(systemName) + ".");
			despawnFleet(raider);
			finishRaid();
			return;
		}
		if (raider.getBattle() != null) return;
		limitTargetsToTradeFleets(raider);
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
		AntebellumModPlugin.log.info("Antebellum: commerce-raid slot freed" + SAWLog.in(systemName) + ".");
	}

	protected void abortBecauseWarEnded() {
		if (done) return;
		if (!outcomeLogged) {
			outcome = describeFailure("War ended; commerce raid cancelled.");
			AntebellumModPlugin.log.info("Antebellum: commerce-raid failure " + outcome + SAWLog.in(systemName));
			outcomeLogged = true;
		}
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

	protected void refreshHostility(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		clearPlayerHostility(fleet);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_PIRATE, true);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_ALLOW_LONG_PURSUIT);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_LOW_REP_IMPACT);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_NO_REP_IMPACT);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_WAR_FLEET);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_NON_AGGRESSIVE);
		hideTransponder(fleet);
		// Faction war already makes this fleet hostile to the Hegemony. A faction hostility flag
		// would cover every Hegemony fleet. Trade-fleet hostility plus the do-not-attack list
		// keeps the hunt on traders. The non-hostile faction flag is not used: the tactical AI
		// returns from that flag before it checks trade fleets, so Hegemony traders would stop
		// being targets too.
		Misc.makeHostileToFaction(fleet, Factions.HEGEMONY, false, 30f);
		Misc.makeHostileToAllTradeFleets(fleet);
	}

	protected void hideTransponder(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_FORCE_TRANSPONDER_OFF, true);
		if (!fleet.hasAbility(Abilities.TRANSPONDER)) fleet.addAbility(Abilities.TRANSPONDER);
		AbilityPlugin transponder = fleet.getAbility(Abilities.TRANSPONDER);
		if (transponder != null && transponder.isActive()) transponder.deactivate();
	}

	protected void clearPlayerHostility(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_HOSTILE);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE);
	}

	/**
	 * Hegemony and Tri-Tachyon are at war, so the raider's AI treats every Hegemony fleet as an
	 * enemy, and a Hegemony fleet that is hostile to the raider also counts. {@code doNotAttack}
	 * is what the tactical AI checks before it keeps a target. Stations, battle forces, patrols,
	 * and other non-traders are refreshed onto that list. A Hegemony trade fleet stays attackable.
	 * The player fleet is left to faction standing with the player.
	 */
	protected void limitTargetsToTradeFleets(CampaignFleetAPI fleet) {
		if (!fleetAlive(fleet) || fleet.getAI() == null || fleet.getContainingLocation() == null) return;
		CampaignFleetAIAPI ai = fleet.getAI();
		List<CampaignFleetAPI> fleets = fleet.getContainingLocation().getFleets();
		if (fleets == null) return;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI other = fleets.get(i);
			if (other == null || other == fleet || other.isPlayerFleet()) continue;
			if (isAllowedPrey(other)) continue;
			ai.doNotAttack(other, 1f);
		}
		if (!(ai instanceof ModularFleetAIAPI)) return;
		ModularFleetAIAPI modular = (ModularFleetAIAPI) ai;
		TacticalModulePlugin tactical = modular.getTacticalModule();
		if (tactical == null) return;
		SectorEntityToken target = tactical.getTarget();
		if (target instanceof CampaignFleetAPI && !isAllowedPrey((CampaignFleetAPI) target)) {
			tactical.setTarget(null);
			tactical.setPriorityTarget(null, 0f, false);
		}
	}

	protected boolean isAllowedPrey(CampaignFleetAPI fleet) {
		if (fleet == null || fleet.isPlayerFleet() || fleet.isStationMode()) return false;
		return isHegemonyTrader(fleet);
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

	protected void postMessage(String text, boolean negative) {
		MessageIntel intel = new MessageIntel(text, negative ? Misc.getNegativeHighlightColor() : Misc.getHighlightColor());
		intel.setIcon(Global.getSettings().getSpriteName("events", "ante_saw_balance"));
		Global.getSector().getIntelManager().addIntel(intel);
	}

	public static String spawnFailure(String reason) {
		String message = describeFailure(reason);
		AntebellumModPlugin.log.info("Antebellum: commerce-raid failure " + message);
		return message;
	}

	public static String describeFailure(String reason) {
		return "Commerce raid failed: " + reason;
	}
}
