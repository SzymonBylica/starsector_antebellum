package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.JumpPointAPI;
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
 * Second AI War anti-raider patrol. A Hegemony force musters at Jangala, Chicomoztoc, or Eventide,
 * travels to the same wait as a Tri-Tachyon commerce raid, and patrols that location. The fleet is a
 * normal Hegemony patrol: it keeps its transponder, is marked as a patrol, and engages hostile fleets
 * through the campaign AI. It does not hunt only trade fleets, and it does not use the commerce
 * raider's pirate flags or trade-only attack list.
 *
 * Combat fleet points are 100, 120, and 140, slightly above the commerce raider's 85, 100, and 115.
 * Destroyed or heavily damaged fleets are already scored by {@link SAWWarScoreListener}. This mission
 * logs the patrol and does not award a second balance amount.
 */
public class SAWAntiRaiderPatrolMission implements EveryFrameScript {

	public static final String[] SOURCES = SAWBattleMission.HEG_SOURCES;
	public static final String[] SOURCE_NAMES = SAWBattleMission.HEG_SOURCE_NAMES;
	/** Absolute maximum, used by the debug command. */
	public static final int MAX_ACTIVE = 10;
	/** The monthly scheduler stops starting patrols at this count. */
	public static final int SCHEDULER_MAX_ACTIVE = 5;

	/** Slightly stronger than {@link SAWCommerceRaidMission#SIZE_FP}. Capped at cruisers. */
	public static final float[] SIZE_FP = {100f, 120f, 140f};
	public static final int MAX_SHIP_SIZE = SAWCommerceRaidMission.MAX_SHIP_SIZE;
	public static final float PREP_DAYS = SAWCommerceRaidMission.PREP_DAYS;
	/** Two campaign months, matching the commerce-raid hunt. */
	public static final float PATROL_DAYS = SAWCommerceRaidMission.HUNT_DAYS;
	public static final float RETURN_DAYS = SAWCommerceRaidMission.RETURN_DAYS;
	public static final float ENGAGE_RANGE = SAWCommerceRaidMission.HUNT_RANGE;
	public static final float JUMP_LEASH = SAWCommerceRaidMission.JUMP_LEASH;
	public static final float STATION_CLEARANCE = SAWCommerceRaidMission.STATION_CLEARANCE;
	public static final float HYPER_ARRIVAL_RANGE = SAWCommerceRaidMission.HYPER_ARRIVAL_RANGE;
	public static final float MOSTLY_DESTROYED_FRACTION = SAWCommerceRaidMission.MOSTLY_DESTROYED_FRACTION;

	public static final String MEM_FLEET = "$ante_saw_antiRaiderPatrol";
	public static final String MEM_ACTIVE = "$ante_saw_antiRaiderPatrolActive";

	protected enum Phase {
		PREP,
		TRAVEL,
		PATROL,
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
	protected CampaignFleetAPI patrol;
	protected SectorEntityToken waitTarget;
	protected Phase phase = Phase.PREP;
	protected long startTimestamp;
	protected long patrolTimestamp;
	protected long returnTimestamp;
	protected boolean outcomeLogged;
	protected String outcome;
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
			return spawnFailure("Ten anti-raider patrols are already active.");
		}
		ResolveResult resolved = resolve(args);
		if (!resolved.ok) return spawnFailure(resolved.error);

		SAWAntiRaiderPatrolMission mission = new SAWAntiRaiderPatrolMission();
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
			if (script instanceof SAWAntiRaiderPatrolMission && !script.isDone()) count++;
		}
		return count;
	}

	public static void abortAll() {
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(Global.getSector().getScripts());
		for (EveryFrameScript script : copy) {
			if (script instanceof SAWAntiRaiderPatrolMission) {
				((SAWAntiRaiderPatrolMission) script).abortBecauseWarEnded();
			}
		}
	}

	public static String describeOptions() {
		return "Targets: " + SAWCommerceRaidTargets.describeTargets()
				+ ". Jangala matches the Corvus system. Chicomoztoc matches the Aztlan system. "
				+ "Yma is the system, not Yama. "
				+ "Sources: Jangala [jangala], Chicomoztoc [chicomoztoc], Eventide [eventide]. "
				+ "random picks a weighted target and a source. "
				+ "Run the command again to start another patrol, including to the same target. "
				+ "Up to 10 anti-raider patrols can run at a time. Hegemony only.";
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
			result.error = "No patrol target given. " + describeOptions();
			return result;
		}
		Random random = new Random();
		String rest = raw;
		if (raw.regionMatches(true, 0, "random", 0, 6) && (raw.length() == 6 || raw.charAt(6) == ' ')) {
			result.targetIndex = SAWCommerceRaidTargets.pickWeighted(random);
			rest = raw.length() == 6 ? "" : raw.substring(6).trim();
		} else {
			int[] found = new int[1];
			int matched = SAWCommerceRaidTargets.matchPrefix(raw, found);
			if (matched < 0) {
				result.error = "\"" + raw + "\" did not match a patrol target. " + describeOptions();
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
				result.error = "\"" + parts[i] + "\" did not match Jangala, Chicomoztoc, or Eventide.";
				return result;
			}
			if (source != null) {
				result.error = "Two source worlds were given.";
				return result;
			}
			source = matched;
		}
		if (source == null) source = pickOwnedSource(random);
		if (source == null) {
			result.error = "No Hegemony patrol source is currently owned by the Hegemony.";
			return result;
		}
		result.sourceId = source;
		result.ok = true;
		return result;
	}

	protected static String matchSource(String token) {
		String norm = normalize(token);
		if ("jangala".equals(norm)) return "jangala";
		if ("chicomoztoc".equals(norm) || "chico".equals(norm)) return "chicomoztoc";
		if ("eventide".equals(norm) || "samarra".equals(norm)) return "eventide";
		return null;
	}

	protected static String pickOwnedSource(Random random) {
		ArrayList<String> open = new ArrayList<String>();
		for (int i = 0; i < SOURCES.length; i++) {
			MarketAPI source = Global.getSector().getEconomy().getMarket(SOURCES[i]);
			if (source != null && source.getPrimaryEntity() != null && Factions.HEGEMONY.equals(source.getFactionId())) {
				open.add(SOURCES[i]);
			}
		}
		if (open.isEmpty()) return null;
		return open.get(random.nextInt(open.size()));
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
		if (system == null) return "Patrol system " + systemName + " is missing.";
		if (source == null || source.getPrimaryEntity() == null) return "Source world " + sourceId + " is missing.";
		if (!Factions.HEGEMONY.equals(source.getFactionId())) {
			return source.getName() + " is not a Hegemony world.";
		}

		rolledFP = rollSize();
		patrol = createPatrol(source, rolledFP);
		if (patrol == null) return "Failed to create the anti-raider patrol at " + source.getName() + ".";
		spawnFP = Math.max(1f, patrol.getFleetPoints());
		waitInHyper = SAWCommerceRaidTargets.SYSTEM_TARGET[resolved.targetIndex];
		waitTarget = SAWCommerceRaidTargets.waitEntity(resolved.targetIndex);
		if (waitTarget == null) {
			despawnFleet(patrol);
			return "Patrol target " + targetName + " is missing.";
		}

		startTimestamp = Global.getSector().getClock().getTimestamp();
		givePrep();
		Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		String message = describeSpawn();
		AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol start " + message);
		postMessage(message, false);
		return null;
	}

	public static float rollSize() {
		return SIZE_FP[new Random().nextInt(SIZE_FP.length)];
	}

	protected CampaignFleetAPI createPatrol(MarketAPI source, float combatFP) {
		FleetParamsV3 params = new FleetParamsV3(
				source,
				source.getLocationInHyperspace(),
				Factions.HEGEMONY,
				null,
				FleetTypes.PATROL_LARGE,
				combatFP,
				0f, 0f, 0f, 0f, 0f,
				0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		params.withOfficers = true;
		params.maxShipSize = MAX_SHIP_SIZE;
		CampaignFleetAPI fleet = FleetFactoryV3.createFleet(params);
		if (fleet == null) return null;
		fleet.setFaction(Factions.HEGEMONY, true);
		fleet.setNoAutoDespawn(Boolean.TRUE);
		fleet.setName("Anti-Raider Patrol");
		fleet.getMemoryWithoutUpdate().set(MEM_FLEET, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_PATROL_FLEET, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_SOURCE_MARKET, source.getId());
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_WAR_FLEET, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_LOW_REP_IMPACT, true);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_PIRATE);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_FORCE_TRANSPONDER_OFF);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_RAIDER);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_FIGHT_TO_THE_LAST);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.DO_NOT_TRY_TO_AVOID_NEARBY_FLEETS);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_ALLOW_LONG_PURSUIT);
		clearPlayerHostility(fleet);
		source.getContainingLocation().spawnFleet(source.getPrimaryEntity(), 80f, 0f, fleet);
		return fleet;
	}

	protected String describeSpawn() {
		String label = targetName != null ? targetName : systemName;
		String wait = waitInHyper ? "patrol the hyperspace jump point near " + label : "patrol " + label + " in " + systemName;
		return "Anti-raider patrol: Hegemony from " + sourceName() + " (" + (int) rolledFP + " combat FP, "
				+ (int) spawnFP + " FP spawned) at " + label + ". "
				+ "The patrol will " + wait + " for 2 months and engage hostile fleets. "
				+ "Prep " + (int) PREP_DAYS + " days. Destroyed hostile fleets are scored by the existing fleet-loss rule.";
	}

	protected void givePrep() {
		MarketAPI source = market(sourceId);
		if (source == null || !fleetAlive(patrol)) return;
		float left = PREP_DAYS - Global.getSector().getClock().getElapsedDaysSince(startTimestamp);
		if (left < 0.2f) left = 0.2f;
		order(FleetAssignment.ORBIT_PASSIVE, source.getPrimaryEntity(), left, "preparing to patrol");
	}

	protected void giveTravel() {
		if (!fleetAlive(patrol) || waitTarget == null) return;
		SectorEntityToken destination = travelTarget();
		if (destination == null) return;
		order(FleetAssignment.GO_TO_LOCATION, destination, 1000f, "traveling to patrol " + systemName);
	}

	/**
	 * A jump-point patrol first goes to the hyperspace entrance, then to the jump point inside the system.
	 * Ordering the in-system jump point from hyperspace can leave the fleet waiting outside.
	 */
	protected SectorEntityToken travelTarget() {
		if (waitInHyper || waitTarget == null) return waitTarget;
		StarSystemAPI system = huntSystem();
		if (system != null && patrol.getContainingLocation() == system) return waitTarget;
		SectorEntityToken entrance = hyperEntrance(system, waitTarget);
		if (entrance == null) return waitTarget;
		if (patrol.isInHyperspace() && Misc.getDistance(patrol, entrance) <= HYPER_ARRIVAL_RANGE) return waitTarget;
		return entrance;
	}

	protected void givePatrol() {
		if (!fleetAlive(patrol) || waitTarget == null) return;
		if (waitInHyper) {
			order(FleetAssignment.PATROL_SYSTEM, waitTarget, PATROL_DAYS + 1f, "patrolling the hyperspace jump point near " + systemName);
		} else {
			order(FleetAssignment.PATROL_SYSTEM, waitTarget, PATROL_DAYS + 1f, "patrolling near a jump point");
		}
	}

	protected void giveEngage(CampaignFleetAPI target) {
		if (!fleetAlive(patrol) || target == null) return;
		order(FleetAssignment.INTERCEPT, target, 1f, "engaging a hostile fleet");
	}

	protected void giveReturn() {
		MarketAPI source = market(sourceId);
		if (!fleetAlive(patrol)) {
			phase = Phase.DONE;
			return;
		}
		if (source == null || source.getPrimaryEntity() == null) {
			despawnFleet(patrol);
			phase = Phase.DONE;
			return;
		}
		if (patrol.getOrbit() != null) patrol.setOrbit(null);
		order(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source.getPrimaryEntity(), 1000f,
				"returning to " + source.getName());
		patrol.setNoAutoDespawn(Boolean.FALSE);
		if (returnTimestamp == 0L) returnTimestamp = Global.getSector().getClock().getTimestamp();
		phase = Phase.RETURN;
	}

	protected void order(FleetAssignment assignment, SectorEntityToken target, float days, String text) {
		if (!fleetAlive(patrol) || assignment == null || target == null) return;
		if (assignmentIs(assignment, target)) return;
		clearPlanetOrbit(patrol);
		patrol.clearAssignments();
		patrol.addAssignment(assignment, target, days, text);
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
		if (!sourcePresent() || huntSystem() == null || !destinationPresent()) {
			failMissingDestination();
			giveReturn();
			maybeFinish();
			return;
		}
		if (!fleetAlive(patrol) || patrol.isEmpty() || patrolDamaged()) {
			fail(patrolDamaged() ? "The anti-raider patrol was heavily damaged." : "The anti-raider patrol was destroyed.");
			giveReturn();
			maybeFinish();
			return;
		}

		keepStationClearance(patrol);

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
				boolean firstArrival = patrolTimestamp == 0L;
				phase = Phase.PATROL;
				if (firstArrival) {
					patrolTimestamp = Global.getSector().getClock().getTimestamp();
					String arrived = "Anti-raider patrol arrived in " + systemName + ".";
					AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol arrival " + arrived);
					postMessage(arrived, false);
				}
				givePatrol();
			} else if (needsOrder(FleetAssignment.GO_TO_LOCATION, travelTarget())) {
				giveTravel();
			}
			break;
		case PATROL:
			if (patrol.getBattle() != null) break;
			if (!waitInHyper && !inHuntSystem()) {
				phase = Phase.TRAVEL;
				giveTravel();
				break;
			}
			if (waitInHyper && fleetAlive(patrol) && !patrol.isInHyperspace()) {
				phase = Phase.TRAVEL;
				giveTravel();
				break;
			}
			if (Global.getSector().getClock().getElapsedDaysSince(patrolTimestamp) >= PATROL_DAYS) {
				succeed();
				giveReturn();
			} else {
				CampaignFleetAPI hostile = findHostile();
				if (hostile != null) {
					if (needsOrder(FleetAssignment.INTERCEPT, hostile)) giveEngage(hostile);
				} else if (waitTarget != null && patrol.getContainingLocation() != waitTarget.getContainingLocation()) {
					if (needsOrder(FleetAssignment.GO_TO_LOCATION, travelTarget())) giveTravel();
				} else if (waitTarget != null && Misc.getDistance(patrol, waitTarget) > JUMP_LEASH) {
					if (needsOrder(FleetAssignment.GO_TO_LOCATION, waitTarget)) giveTravel();
				} else if (needsOrder(FleetAssignment.PATROL_SYSTEM, waitTarget)) {
					givePatrol();
				}
			}
			break;
		default:
			break;
		}
		maybeFinish();
	}

	/**
	 * Nearest hostile fleet in the same location. Trade fleets, war fleets, raiders, and other
	 * hostiles all count. Stations are skipped so a fight does not pull a station in. The player
	 * fleet is left to faction standing.
	 */
	protected CampaignFleetAPI findHostile() {
		if (!fleetAlive(patrol) || patrol.getContainingLocation() == null) return null;
		LocationAPI location = patrol.getContainingLocation();
		CampaignFleetAPI best = null;
		float bestDist = ENGAGE_RANGE;
		List<CampaignFleetAPI> fleets = location.getFleets();
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI other = fleets.get(i);
			if (!fleetAlive(other) || other.isEmpty() || other.isPlayerFleet()) continue;
			if (other.isStationMode()) continue;
			if (other == patrol) continue;
			if (!patrol.isHostileTo(other)) continue;
			if (nearHostileStation(other)) continue;
			float dist = Misc.getDistance(patrol, other);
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
		if (!fleetAlive(fleet) || fleet.getContainingLocation() == null || !fleetAlive(patrol)) return false;
		List<CampaignFleetAPI> fleets = fleet.getContainingLocation().getFleets();
		if (fleets == null) return false;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI other = fleets.get(i);
			if (!fleetAlive(other) || !other.isStationMode()) continue;
			if (!patrol.isHostileTo(other)) continue;
			if (Misc.getDistance(fleet, other) <= STATION_CLEARANCE) return true;
		}
		return false;
	}

	protected void repairJumpTarget() {
		if (phase == Phase.RETURN || phase == Phase.DONE) return;
		if (waitTarget != null && waitStillValid()) return;
		if (targetKey == null) return;
		int index = SAWCommerceRaidTargets.findTarget(targetKey);
		if (index < 0) return;
		SectorEntityToken replacement = SAWCommerceRaidTargets.waitEntity(index);
		if (replacement != null) waitTarget = replacement;
		waitInHyper = SAWCommerceRaidTargets.SYSTEM_TARGET[index];
	}

	protected boolean waitStillValid() {
		if (waitTarget == null || waitTarget.getContainingLocation() == null) return false;
		if (waitInHyper) return waitTarget.isInHyperspace() && isFringeJump(waitTarget);
		return inSystemJump(huntSystem(), waitTarget);
	}

	protected boolean inSystemJump(StarSystemAPI system, SectorEntityToken jump) {
		if (system == null || jump == null) return false;
		if (jump.getContainingLocation() != system) return false;
		if (jump.isInHyperspace()) return false;
		return isFringeJump(jump);
	}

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

	protected boolean arrived() {
		if (!fleetAlive(patrol) || waitTarget == null) return false;
		if (waitInHyper) {
			if (!patrol.isInHyperspace()) return false;
			return Misc.getDistance(patrol, waitTarget) <= HYPER_ARRIVAL_RANGE;
		}
		StarSystemAPI system = huntSystem();
		if (system == null || patrol.getContainingLocation() != system) return false;
		float reach = waitTarget.getRadius() + patrol.getRadius() + SAWDisruptPlanetMission.RAID_HOLD_MARGIN;
		return Misc.getDistance(patrol, waitTarget) <= reach;
	}

	protected boolean inHuntSystem() {
		StarSystemAPI system = huntSystem();
		return fleetAlive(patrol) && system != null && patrol.getContainingLocation() == system;
	}

	protected boolean patrolDamaged() {
		if (!fleetAlive(patrol) || spawnFP <= 0f) return false;
		return patrol.getFleetPoints() <= spawnFP * MOSTLY_DESTROYED_FRACTION;
	}

	protected void succeed() {
		if (outcomeLogged) return;
		outcomeLogged = true;
		outcome = "Anti-raider patrol finished in " + systemName + ".";
		AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol success " + outcome
				+ " Fleet-loss scoring already awards destroyed hostile fleets. No extra mission points.");
		postMessage(outcome, false);
	}

	protected void failMissingDestination() {
		if (missingLogged) return;
		missingLogged = true;
		fail(!sourcePresent()
				? "The source market disappeared."
				: "The patrol destination disappeared.");
	}

	protected void fail(String reason) {
		if (outcomeLogged) return;
		outcomeLogged = true;
		outcome = describeFailure(reason);
		AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol failure " + outcome + SAWLog.in(systemName));
		postMessage(outcome, true);
	}

	protected void tickReturn() {
		if (SAWFleetDespawn.finished(patrol)) {
			finishPatrol();
			return;
		}
		MarketAPI source = market(sourceId);
		if (returnTimestamp != 0L
				&& Global.getSector().getClock().getElapsedDaysSince(returnTimestamp) >= RETURN_DAYS) {
			AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol return timed out; despawning the patrol"
					+ SAWLog.in(systemName) + ".");
			despawnFleet(patrol);
			finishPatrol();
			return;
		}
		if (patrol.getBattle() != null) return;
		if (source == null || source.getPrimaryEntity() == null) {
			despawnFleet(patrol);
			finishPatrol();
			return;
		}
		if (!assignmentIs(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source.getPrimaryEntity())) {
			giveReturn();
		}
	}

	protected void finishPatrol() {
		phase = Phase.DONE;
		done = true;
		refreshActiveFlag();
		AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol slot freed" + SAWLog.in(systemName) + ".");
	}

	protected void abortBecauseWarEnded() {
		if (done) return;
		if (!outcomeLogged) {
			outcome = describeFailure("War ended; anti-raider patrol cancelled.");
			AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol failure " + outcome + SAWLog.in(systemName));
			outcomeLogged = true;
		}
		despawnFleet(patrol);
		done = true;
		refreshActiveFlag();
	}

	protected void maybeFinish() {
		if (phase != Phase.DONE && phase != Phase.RETURN) return;
		if (phase == Phase.RETURN && fleetAlive(patrol)) return;
		done = true;
		refreshActiveFlag();
	}

	protected static void refreshActiveFlag() {
		if (isActive()) Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		else Global.getSector().getMemoryWithoutUpdate().unset(MEM_ACTIVE);
	}

	protected boolean needsOrder(FleetAssignment assignment, SectorEntityToken target) {
		if (!fleetAlive(patrol) || patrol.getBattle() != null) return false;
		return !assignmentIs(assignment, target);
	}

	protected boolean assignmentIs(FleetAssignment assignment, SectorEntityToken target) {
		if (!fleetAlive(patrol)) return false;
		FleetAssignmentDataAPI current = patrol.getCurrentAssignment();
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

	protected MarketAPI market(String id) {
		return Global.getSector().getEconomy().getMarket(id);
	}

	protected boolean sourcePresent() {
		MarketAPI source = market(sourceId);
		return source != null && source.getPrimaryEntity() != null;
	}

	protected boolean destinationPresent() {
		return waitTarget != null && waitTarget.getContainingLocation() != null;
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
		AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol failure " + message);
		return message;
	}

	public static String describeFailure(String reason) {
		return "Anti-raider patrol failed: " + reason;
	}
}
