package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.ai.FleetAssignmentDataAPI;
import com.fs.starfarer.api.campaign.ai.ModularFleetAIAPI;
import com.fs.starfarer.api.campaign.ai.NavigationModulePlugin;
import com.fs.starfarer.api.campaign.ai.TacticalModulePlugin;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3;
import com.fs.starfarer.api.impl.campaign.fleets.FleetParamsV3;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.sd.SDResolution;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD.BombardType;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Special Second AI War invasion. Not on a spawn cooldown. A strong fleet travels to the target,
 * fights the station if one is present, bombards, then holds the planet for {@link #INVADE_DAYS}.
 * If that hold is uninterrupted, the market changes to the invading faction.
 *
 * The debug spawn is a pirate fleet from Kanta's Den to Tibicena. A later devastation rule can
 * call {@link #spawn(String, String, String)} for the same mission.
 */
public class SAWInvasionMission implements EveryFrameScript {

	public static final String DEBUG_FACTION = Factions.PIRATES;
	public static final String DEBUG_SOURCE = "kantas_den";
	public static final String DEBUG_TARGET = "tibicena";

	/** Stronger than a heavy tactical attack, which tops out at 320 combat fleet points. */
	public static final float INVASION_COMBAT_FP = 450f;
	public static final int INVASION_TRANSPORTS = 6;
	public static final String TRANSPORT_VARIANT = SAWDisruptPlanetMission.TRANSPORT_VARIANT;

	public static final float BIGGEST_COMBAT_FP = SAWTacticalAttackMission.BIGGEST_COMBAT_FP;
	public static final float WEAKER_COMBAT_FP = SAWTacticalAttackMission.WEAKER_COMBAT_FP;
	public static final float PICKET_COMBAT_FP = SAWTacticalAttackMission.PICKET_COMBAT_FP;
	public static final float BOMBARD_STRENGTH_FRACTION = SAWTacticalAttackMission.BOMBARD_STRENGTH_FRACTION;

	public static final float PREP_DAYS = SAWDisruptPlanetMission.PREP_DAYS;
	public static final float BOMBARD_DAYS = SAWDisruptPlanetMission.RAID_DAYS;
	/** Placeholder length. The hold is meant to be lengthened after playtest. */
	public static final float INVADE_DAYS = 7f;
	/** After a successful capture, the invasion fleet stays at the planet before despawning there. */
	public static final float OCCUPY_DAYS = 2f;
	public static final float HOLD_MARGIN = SAWDisruptPlanetMission.RAID_HOLD_MARGIN;
	public static final float DEFENDER_LIFETIME_DAYS = SAWDisruptPlanetMission.DEFENDER_LIFETIME_DAYS;
	public static final float DEFENDER_PURSUE_RANGE = SAWDisruptPlanetMission.DEFENDER_PURSUE_RANGE;
	public static final float MOSTLY_DESTROYED_FRACTION = SAWDisruptPlanetMission.MOSTLY_DESTROYED_FRACTION;

	public static final String MEM_ATTACKER = "$ante_saw_invasionAttacker";
	public static final String MEM_DEFENDER = "$ante_saw_invasionDefender";
	public static final String MEM_ACTIVE = "$ante_saw_invasionActive";

	protected enum Phase {
		PREP,
		TRAVEL,
		STATION,
		BOMBARD,
		INVADE,
		OCCUPY,
		RETURN,
		DONE,
	}

	protected enum DefenderRoll {
		SAME,
		WEAKER,
		PICKET,
	}

	protected String sourceId;
	protected String targetId;
	protected String attackerFactionId;
	protected String defenderFactionId;
	protected DefenderRoll defenderRoll;
	protected float attackerCombatFP;
	protected float attackerSpawnFP;
	protected float defenderCombatFP;

	protected CampaignFleetAPI attacker;
	protected CampaignFleetAPI defender;
	protected Phase phase = Phase.PREP;
	protected long startTimestamp;
	protected long defenderSpawnTimestamp;
	protected long bombardStartTimestamp;
	protected long invadeStartTimestamp;
	protected long occupyStartTimestamp;
	protected boolean stationFightStarted;
	protected boolean bombardAttempted;
	protected boolean succeeded;
	protected boolean failed;
	protected String outcome;
	protected boolean done;

	public static String spawnDebug() {
		return spawn(DEBUG_FACTION, DEBUG_SOURCE, DEBUG_TARGET);
	}

	/**
	 * Starts one invasion. There is no cooldown. A target that already has an invasion is refused.
	 */
	public static String spawn(String factionId, String sourceKey, String targetKey) {
		if (!SecondAIWar.isActive()) {
			return spawnFailure(targetKey, factionId, "The Second AI War event is not running. Use AnteWarStart first.");
		}
		if (factionId == null || Global.getSector().getFaction(factionId) == null) {
			return spawnFailure(targetKey, factionId, "Invading faction is missing.");
		}
		MarketAPI source = findMarket(sourceKey);
		MarketAPI target = findMarket(targetKey);
		if (source == null || source.getPrimaryEntity() == null) {
			return spawnFailure(targetKey, factionId, "Source market " + sourceKey + " is missing.");
		}
		if (target == null || target.getPrimaryEntity() == null) {
			return spawnFailure(targetKey, factionId, "Target market " + targetKey + " is missing.");
		}
		if (!factionId.equals(source.getFactionId())) {
			return spawnFailure(target.getId(), factionId,
					source.getName() + " is not owned by " + factionDisplayName(factionId) + ".");
		}
		if (factionId.equals(target.getFactionId())) {
			return spawnFailure(target.getId(), factionId, target.getName() + " is already owned by the invader.");
		}
		if (isTargetActive(target.getId())) {
			return spawnFailure(target.getId(), factionId, "An invasion is already active for that target.");
		}

		SAWInvasionMission mission = new SAWInvasionMission();
		String error = mission.begin(factionId, source, target);
		if (error != null) return spawnFailure(target.getId(), factionId, error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	public static boolean isTargetActive(String targetId) {
		if (targetId == null) return false;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof SAWInvasionMission) || script.isDone()) continue;
			if (targetId.equals(((SAWInvasionMission) script).targetId)) return true;
		}
		return false;
	}

	public static void abortAll() {
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(Global.getSector().getScripts());
		for (EveryFrameScript script : copy) {
			if (script instanceof SAWInvasionMission) {
				((SAWInvasionMission) script).abortBecauseWarEnded();
			}
		}
	}

	public static String describeOptions() {
		return "Debug invasion: pirates from Kanta's Den [kantas_den] to Tibicena [tibicena]. "
				+ "The fleet fights the station if one is present, bombards, then invades for "
				+ (int) INVADE_DAYS + " days. An uninterrupted invasion gives the planet to the invader, "
				+ "and the fleet stays there for " + (int) OCCUPY_DAYS + " days before despawning. "
				+ "There is no spawn cooldown.";
	}

	protected String begin(String factionId, MarketAPI source, MarketAPI target) {
		sourceId = source.getId();
		targetId = target.getId();
		attackerFactionId = factionId;
		defenderFactionId = target.getFactionId();

		attackerCombatFP = INVASION_COMBAT_FP;
		attacker = createWarFleet(source, attackerFactionId, attackerCombatFP, FleetTypes.TASK_FORCE, -1);
		if (attacker == null) return "Failed to create the invasion fleet at " + source.getName() + ".";
		addTransports(attacker);
		attackerSpawnFP = Math.max(1f, attacker.getFleetPoints());

		defenderRoll = rollDefender();
		if (defenderRoll == DefenderRoll.SAME) defenderCombatFP = BIGGEST_COMBAT_FP;
		else if (defenderRoll == DefenderRoll.WEAKER) defenderCombatFP = WEAKER_COMBAT_FP;
		else defenderCombatFP = PICKET_COMBAT_FP;

		String defenderType = defenderRoll == DefenderRoll.PICKET ? FleetTypes.PATROL_SMALL : FleetTypes.PATROL_LARGE;
		int maxShipSize = defenderRoll == DefenderRoll.PICKET ? 2 : -1;
		defender = createWarFleet(target, defenderFactionId, defenderCombatFP, defenderType, maxShipSize);
		if (defender == null) {
			despawnFleet(attacker);
			return "Failed to create the defending fleet at " + target.getName() + ".";
		}

		placeAt(attacker, source.getPrimaryEntity(), 80f);
		placeAt(defender, target.getPrimaryEntity(), 120f);
		configureAttacker(attacker, target);
		configureDefender(defender, target);

		startTimestamp = Global.getSector().getClock().getTimestamp();
		defenderSpawnTimestamp = startTimestamp;
		phase = Phase.PREP;
		givePrepAssignments(source);

		Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		AntebellumModPlugin.log.info("Antebellum: invasion spawned " + source.getName() + " -> "
				+ target.getName() + " faction=" + attackerFactionId
				+ " attackerCombatFP=" + (int) attackerCombatFP
				+ " attackerFP=" + (int) attackerSpawnFP
				+ " defenderRoll=" + defenderRoll + " defenderCombatFP=" + (int) defenderCombatFP);
		postMessage(describeSpawn(), false);
		return null;
	}

	protected String describeSpawn() {
		MarketAPI source = market(sourceId);
		MarketAPI target = market(targetId);
		String sourceName = source != null ? source.getName() : sourceId;
		String targetName = target != null ? target.getName() : targetId;
		return attackerFactionName() + " invasion: " + sourceName + " -> " + targetName
				+ ". Invasion fleet " + (int) attackerSpawnFP + " FP after transports ("
				+ (int) attackerCombatFP + " combat FP + " + INVASION_TRANSPORTS + " Valkyries). Defender "
				+ defenderRoll.name().toLowerCase() + " (" + (int) defenderCombatFP + " combat FP). "
				+ "Prep " + (int) PREP_DAYS + " days, then station fight if a station is present, then bombard, "
				+ "then invade for " + (int) INVADE_DAYS + " days. An uninterrupted invasion takes the planet, "
				+ "and the fleet stays there for " + (int) OCCUPY_DAYS + " days before despawning.";
	}

	protected DefenderRoll rollDefender() {
		float r = new Random().nextFloat();
		if (r < 0.20f) return DefenderRoll.SAME;
		if (r < 0.60f) return DefenderRoll.WEAKER;
		return DefenderRoll.PICKET;
	}

	protected CampaignFleetAPI createWarFleet(MarketAPI source, String factionId, float combatFP, String fleetType,
			int maxShipSize) {
		FleetParamsV3 params = new FleetParamsV3(
				source,
				source.getLocationInHyperspace(),
				factionId,
				null,
				fleetType,
				combatFP,
				0f, 0f, 0f, 0f, 0f,
				0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		params.withOfficers = true;
		if (maxShipSize > 0) params.maxShipSize = maxShipSize;
		CampaignFleetAPI fleet = FleetFactoryV3.createFleet(params);
		if (fleet == null) return null;
		fleet.setFaction(factionId, true);
		fleet.setNoAutoDespawn(Boolean.TRUE);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_WAR_FLEET, true);
		clearPlayerHostility(fleet);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_LOW_REP_IMPACT, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_FIGHT_TO_THE_LAST, true);
		holdMissionCourse(fleet);
		return fleet;
	}

	protected void addTransports(CampaignFleetAPI fleet) {
		for (int i = 0; i < INVASION_TRANSPORTS; i++) {
			FleetMemberAPI member = Global.getFactory().createFleetMember(
					com.fs.starfarer.api.fleet.FleetMemberType.SHIP, TRANSPORT_VARIANT);
			if (member != null) fleet.getFleetData().addFleetMember(member);
		}
		fleet.getFleetData().updateCargoCapacities();
		int cap = Math.round(fleet.getCargo().getMaxPersonnel());
		if (cap > 0) {
			fleet.getCargo().addMarines(Math.max(0, cap - fleet.getCargo().getMarines()));
			fleet.getCargo().addCrew(Math.max(0, cap - fleet.getCargo().getCrew() - fleet.getCargo().getMarines()));
		}
		fleet.forceSync();
	}

	protected void placeAt(CampaignFleetAPI fleet, SectorEntityToken around, float offset) {
		around.getContainingLocation().spawnFleet(around, offset, 0f, fleet);
	}

	protected void configureAttacker(CampaignFleetAPI fleet, MarketAPI target) {
		fleet.setName("Invasion Fleet");
		fleet.getMemoryWithoutUpdate().set(MEM_ATTACKER, true);
		makeHostileTo(fleet, target.getFactionId());
		holdMissionCourse(fleet);
	}

	protected void configureDefender(CampaignFleetAPI fleet, MarketAPI target) {
		fleet.setName(target.getName() + (defenderRoll == DefenderRoll.PICKET ? " Picket" : " Defense Fleet"));
		fleet.getMemoryWithoutUpdate().set(MEM_DEFENDER, true);
		makeHostileTo(fleet, attackerFactionId);
		holdMissionCourse(fleet);
		giveDefenderOrbit(fleet, target);
	}

	protected void holdMissionCourse(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_FLEET_DO_NOT_GET_SIDETRACKED, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_BUSY, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_NO_MILITARY_RESPONSE, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_NOT_CHASING_GHOST, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.DO_NOT_TRY_TO_AVOID_NEARBY_FLEETS, true);
	}

	protected void ignoreInterdictionRetreat() {
		if (!fleetAlive(attacker) || attacker.getAI() == null) return;
		if (!(attacker.getAI() instanceof ModularFleetAIAPI)) return;
		NavigationModulePlugin nav = ((ModularFleetAIAPI) attacker.getAI()).getNavModule();
		if (nav != null) nav.clearAvoidList();
	}

	protected void giveDefenderOrbit(CampaignFleetAPI fleet, MarketAPI target) {
		if (fleet == null || target == null || target.getPrimaryEntity() == null) return;
		SectorEntityToken planet = target.getPrimaryEntity();
		fleet.clearAssignments();
		fleet.addAssignment(FleetAssignment.ORBIT_AGGRESSIVE, planet, DEFENDER_LIFETIME_DAYS,
				"defending " + target.getName());
		clearPlanetOrbit(fleet);
	}

	protected void clearPlanetOrbit(CampaignFleetAPI fleet) {
		if (fleet == null || fleet.getOrbit() == null) return;
		if (fleet.getCircularOrbitPeriod() <= 0f) return;
		fleet.setOrbit(null);
		if (fleet.getVelocity() != null) fleet.getVelocity().set(0f, 0f);
	}

	protected void makeHostileTo(CampaignFleetAPI fleet, String factionId) {
		if (fleet == null || factionId == null) return;
		clearPlayerHostility(fleet);
		Misc.makeHostileToFaction(fleet, factionId, 30f);
	}

	protected void clearPlayerHostility(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_HOSTILE);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE);
	}

	protected void refreshMissionHostility() {
		MarketAPI target = market(targetId);
		if (fleetAlive(attacker) && target != null) {
			makeHostileTo(attacker, target.getFactionId());
		}
		if (fleetAlive(defender) && attackerFactionId != null) {
			makeHostileTo(defender, attackerFactionId);
		}
	}

	protected void givePrepAssignments(MarketAPI source) {
		if (attacker == null || source == null || source.getPrimaryEntity() == null) return;
		float left = PREP_DAYS - Global.getSector().getClock().getElapsedDaysSince(startTimestamp);
		if (left < 0.2f) left = 0.2f;
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		attacker.addAssignment(FleetAssignment.ORBIT_PASSIVE, source.getPrimaryEntity(), left,
				"preparing to invade " + nameOf(targetId));
	}

	protected void giveTravelAssignments(MarketAPI target) {
		if (attacker == null || target == null || target.getPrimaryEntity() == null) return;
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		ignoreInterdictionRetreat();
		SectorEntityToken destination = target.getPrimaryEntity();
		if (stationCanFight(target)) {
			CampaignFleetAPI station = Misc.getStationFleet(target);
			if (station != null) destination = station;
			else {
				SectorEntityToken stationEntity = Misc.getStationEntity(target, attacker);
				if (stationEntity != null) destination = stationEntity;
			}
		}
		attacker.addAssignment(FleetAssignment.GO_TO_LOCATION, destination, 1000f,
				"traveling to invade " + target.getName());
	}

	protected void giveStationAttack(MarketAPI target) {
		if (attacker == null || target == null) return;
		CampaignFleetAPI station = Misc.getStationFleet(target);
		SectorEntityToken attackTarget = station;
		if (attackTarget == null) attackTarget = Misc.getStationEntity(target, attacker);
		if (attackTarget == null) attackTarget = target.getPrimaryEntity();
		if (attackTarget == null) return;
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		attacker.addAssignment(FleetAssignment.ATTACK_LOCATION, attackTarget, 1000f,
				"attacking the station at " + target.getName());
	}

	protected void giveBombardHold(MarketAPI target) {
		if (attacker == null || target == null || target.getPrimaryEntity() == null) return;
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		attacker.addAssignment(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity(), BOMBARD_DAYS + 1f,
				"bombarding " + target.getName());
	}

	protected void giveInvadeHold(MarketAPI target) {
		if (attacker == null || target == null || target.getPrimaryEntity() == null) return;
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		attacker.addAssignment(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity(), INVADE_DAYS + 1f,
				"invading " + target.getName());
	}

	protected void giveOccupyHold(MarketAPI target) {
		if (attacker == null || target == null || target.getPrimaryEntity() == null) return;
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		attacker.addAssignment(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity(), OCCUPY_DAYS + 1f,
				"holding " + target.getName());
	}

	protected void giveReturnAssignments(MarketAPI source, boolean despawn) {
		if (!fleetAlive(attacker) || source == null || source.getPrimaryEntity() == null) {
			despawnFleet(attacker);
			return;
		}
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		FleetAssignment assignment = despawn ? FleetAssignment.GO_TO_LOCATION_AND_DESPAWN : FleetAssignment.GO_TO_LOCATION;
		attacker.addAssignment(assignment, source.getPrimaryEntity(), 1000f,
				"returning to " + source.getName());
		if (despawn) attacker.setNoAutoDespawn(Boolean.FALSE);
	}

	protected boolean isResupplying(CampaignFleetAPI fleet) {
		FleetAssignmentDataAPI current = fleet != null ? fleet.getCurrentAssignment() : null;
		return current != null && current.getAssignment() == FleetAssignment.RESUPPLY;
	}

	protected boolean assignmentIs(CampaignFleetAPI fleet, FleetAssignment assignment, SectorEntityToken target) {
		if (fleet == null) return false;
		FleetAssignmentDataAPI current = fleet.getCurrentAssignment();
		if (current == null || current.getAssignment() != assignment) return false;
		return target == null || current.getTarget() == target;
	}

	protected boolean attackerNeedsOrder(FleetAssignment assignment, SectorEntityToken target) {
		if (!fleetAlive(attacker) || attacker.getBattle() != null) return false;
		holdMissionCourse(attacker);
		if (isResupplying(attacker)) return false;
		return !assignmentIs(attacker, assignment, target);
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

		float days = Global.getSector().getClock().convertToDays(amount);
		refreshMissionHostility();
		ignoreInterdictionRetreat();
		tickDefender(days);

		MarketAPI source = market(sourceId);
		MarketAPI target = market(targetId);
		if (source == null || target == null || source.getPrimaryEntity() == null || target.getPrimaryEntity() == null) {
			fail("Target or source market disappeared.");
			finishFleets(source);
			return;
		}
		if (phase != Phase.DONE && phase != Phase.RETURN && phase != Phase.OCCUPY
				&& defenderFactionId != null && !defenderFactionId.equals(target.getFactionId())) {
			fail(target.getName() + " is no longer owned by the defending faction.");
			finishFleets(source);
			return;
		}

		if (phase != Phase.DONE && phase != Phase.RETURN && phase != Phase.OCCUPY) {
			if (!fleetAlive(attacker) || attacker.isEmpty()) {
				fail("The invasion fleet was destroyed.");
				finishFleets(source);
				return;
			}
			if (attacker.getFleetPoints() <= attackerSpawnFP * MOSTLY_DESTROYED_FRACTION) {
				fail("The invasion fleet was mostly destroyed.");
				phase = Phase.RETURN;
				giveReturnAssignments(source, true);
				return;
			}
		}

		if (fleetAlive(attacker) && attacker.getBattle() != null) {
			return;
		}

		switch (phase) {
		case PREP:
			if (Global.getSector().getClock().getElapsedDaysSince(startTimestamp) >= PREP_DAYS) {
				phase = Phase.TRAVEL;
				giveTravelAssignments(target);
			} else if (attackerNeedsOrder(FleetAssignment.ORBIT_PASSIVE, source.getPrimaryEntity())) {
				givePrepAssignments(source);
			}
			break;
		case TRAVEL:
			holdMissionCourse(attacker);
			if (inPlanetRange(attacker, target) || inStationRange(attacker, target)) {
				beginAtPlanet(target);
			} else if (travelNeedsOrder(target)) {
				giveTravelAssignments(target);
			}
			break;
		case STATION:
			if (!holdingPlanet(attacker, target)) {
				fail("The invasion fleet was driven off " + target.getName() + ".");
				finishFleets(source);
				return;
			}
			if (!stationCanFight(target)) {
				beginBombardHold(target);
			} else {
				CampaignFleetAPI station = Misc.getStationFleet(target);
				if (attackerNeedsOrder(FleetAssignment.ATTACK_LOCATION, station)) {
					giveStationAttack(target);
				}
			}
			break;
		case BOMBARD:
			if (!holdingPlanet(attacker, target)) {
				fail("The invasion fleet was driven off " + target.getName() + ".");
				finishFleets(source);
				return;
			}
			if (attackerNeedsOrder(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
				giveBombardHold(target);
			}
			if (Global.getSector().getClock().getElapsedDaysSince(bombardStartTimestamp) >= BOMBARD_DAYS) {
				attemptBombard(target, source);
			}
			break;
		case INVADE:
			if (!holdingPlanet(attacker, target)) {
				fail("The invasion of " + target.getName() + " was interrupted.");
				finishFleets(source);
				return;
			}
			if (attackerNeedsOrder(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
				giveInvadeHold(target);
			}
			playInvasionBombardment(target);
			if (Global.getSector().getClock().getElapsedDaysSince(invadeStartTimestamp) >= INVADE_DAYS) {
				capture(target);
			}
			break;
		case OCCUPY:
			if (!fleetAlive(attacker) || attacker.isEmpty()) {
				completeReturn();
				return;
			}
			if (attackerNeedsOrder(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
				giveOccupyHold(target);
			}
			if (Global.getSector().getClock().getElapsedDaysSince(occupyStartTimestamp) >= OCCUPY_DAYS) {
				despawnFleet(attacker);
				completeReturn();
			}
			break;
		case RETURN:
			if (!fleetAlive(attacker) || attacker.isDespawning() || attacker.getContainingLocation() == null) {
				completeReturn();
			} else if (source.getPrimaryEntity() != null
					&& attacker.getContainingLocation() == source.getPrimaryEntity().getContainingLocation()
					&& Misc.getDistance(attacker, source.getPrimaryEntity()) < 400f) {
				despawnFleet(attacker);
				completeReturn();
			} else if (attackerNeedsOrder(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source.getPrimaryEntity())) {
				giveReturnAssignments(source, true);
			}
			break;
		case DONE:
			maybeFinish();
			break;
		}

		maybeFinish();
	}

	protected void tickDefender(float days) {
		if (!fleetAlive(defender)) {
			defender = null;
			return;
		}
		if (Global.getSector().getClock().getElapsedDaysSince(defenderSpawnTimestamp) >= DEFENDER_LIFETIME_DAYS) {
			despawnFleet(defender);
			defender = null;
			return;
		}
		MarketAPI target = market(targetId);
		if (target == null || target.getPrimaryEntity() == null || defender.getBattle() != null) return;
		holdMissionCourse(defender);
		if (isResupplying(defender)) return;
		if (!assignmentIs(defender, FleetAssignment.ORBIT_AGGRESSIVE, target.getPrimaryEntity())
				&& !assignmentIs(defender, FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
			giveDefenderOrbit(defender, target);
		} else {
			clearPlanetOrbit(defender);
		}
		limitDefenderPursuit(target);
	}

	protected void limitDefenderPursuit(MarketAPI target) {
		if (!fleetAlive(defender) || defender.getAI() == null || defender.getBattle() != null) return;
		if (!(defender.getAI() instanceof ModularFleetAIAPI)) return;
		TacticalModulePlugin tactical = ((ModularFleetAIAPI) defender.getAI()).getTacticalModule();
		if (tactical == null) return;
		SectorEntityToken pursuit = tactical.getTarget();
		if (pursuit == null) return;
		if (pursuit.getContainingLocation() == defender.getContainingLocation()
				&& Misc.getDistance(defender, pursuit) <= DEFENDER_PURSUE_RANGE) {
			return;
		}
		tactical.setTarget(null);
		tactical.forceTargetReEval();
		if (target != null && target.getPrimaryEntity() != null
				&& !assignmentIs(defender, FleetAssignment.ORBIT_AGGRESSIVE, target.getPrimaryEntity())) {
			giveDefenderOrbit(defender, target);
		}
	}

	protected void beginAtPlanet(MarketAPI target) {
		if (stationCanFight(target)) {
			stationFightStarted = true;
			phase = Phase.STATION;
			giveStationAttack(target);
			AntebellumModPlugin.log.info("Antebellum: invasion engaging station at " + target.getName());
			return;
		}
		stationFightStarted = false;
		AntebellumModPlugin.log.info("Antebellum: invasion found no fighting station at " + target.getName()
				+ "; skipping the station fight.");
		beginBombardHold(target);
	}

	protected void beginBombardHold(MarketAPI target) {
		phase = Phase.BOMBARD;
		bombardStartTimestamp = Global.getSector().getClock().getTimestamp();
		giveBombardHold(target);
	}

	protected void attemptBombard(MarketAPI target, MarketAPI source) {
		if (bombardAttempted) return;
		bombardAttempted = true;

		if (!strongEnoughToBombard()) {
			fail("The invasion fleet was below half its spawn strength ("
					+ attacker.getFleetPoints() + " of " + (int) attackerSpawnFP
					+ " FP) and did not bombard " + target.getName() + ".");
			phase = Phase.RETURN;
			giveReturnAssignments(source, true);
			return;
		}

		FactionAPI faction = Global.getSector().getFaction(attackerFactionId);
		if (faction == null || target.getPrimaryEntity() == null) {
			fail("Tactical bombardment of " + target.getName() + " could not start.");
			phase = Phase.RETURN;
			giveReturnAssignments(source, true);
			return;
		}

		String hit = describeBombardTargets(target);
		new MarketCMD(target.getPrimaryEntity()).doBombardment(faction, BombardType.TACTICAL);
		String stationNote = stationFightStarted ? " after defeating the station" : " with no station fight";
		String bombard = "Invasion fleet bombarded " + target.getName() + stationNote + ". Disrupted " + hit + ".";
		AntebellumModPlugin.log.info("Antebellum: invasion " + bombard);
		postMessage(bombard, false);
		beginInvade(target);
	}

	protected void beginInvade(MarketAPI target) {
		phase = Phase.INVADE;
		invadeStartTimestamp = Global.getSector().getClock().getTimestamp();
		giveInvadeHold(target);
		playInvasionBombardment(target);
		String text = attackerFactionName() + " invasion fleet is invading " + target.getName()
				+ ". The hold lasts " + (int) INVADE_DAYS + " days.";
		AntebellumModPlugin.log.info("Antebellum: invasion " + text);
		postMessage(text, false);
	}

	/**
	 * Vanilla bombardment glow. Visual only: the tactical disruption already happened before the invasion hold.
	 * {@link MarketCMD#addBombardVisual} plays only while the planet is in the player's current location.
	 */
	protected void playInvasionBombardment(MarketAPI target) {
		if (target == null || target.getPrimaryEntity() == null) return;
		SectorEntityToken planet = target.getPrimaryEntity();
		if (bombardmentVisualRunning(planet)) return;
		MarketCMD.addBombardVisual(planet);
	}

	protected boolean bombardmentVisualRunning(SectorEntityToken planet) {
		if (planet == null || planet.getScripts() == null) return false;
		for (EveryFrameScript script : planet.getScripts()) {
			if (script instanceof MarketCMD.BombardmentAnimation && !script.isDone()) return true;
		}
		return false;
	}

	protected void capture(MarketAPI target) {
		if (target == null) return;
		String previous = factionDisplayName(target.getFactionId());
		SDResolution.changeFaction(target, attackerFactionId, null, 0);
		if (target.getPrimaryEntity() != null) target.getPrimaryEntity().setFaction(attackerFactionId);
		if (Factions.PIRATES.equals(attackerFactionId)) target.setFreePort(true);
		if (fleetAlive(defender)) {
			despawnFleet(defender);
			defender = null;
		}
		succeeded = true;
		outcome = attackerFactionName() + " took " + target.getName() + " from " + previous + ".";
		AntebellumModPlugin.log.info("Antebellum: invasion " + outcome);
		postMessage(outcome, false);
		beginOccupy(target);
	}

	protected void beginOccupy(MarketAPI target) {
		phase = Phase.OCCUPY;
		occupyStartTimestamp = Global.getSector().getClock().getTimestamp();
		giveOccupyHold(target);
		AntebellumModPlugin.log.info("Antebellum: invasion fleet holding " + target.getName()
				+ " for " + (int) OCCUPY_DAYS + " days before despawning there.");
	}

	protected boolean strongEnoughToBombard() {
		if (!fleetAlive(attacker)) return false;
		return attacker.getFleetPoints() >= attackerSpawnFP * BOMBARD_STRENGTH_FRACTION;
	}

	protected boolean stationCanFight(MarketAPI target) {
		if (target == null) return false;
		CampaignFleetAPI station = Misc.getStationFleet(target);
		if (station == null || !station.isAlive() || station.isEmpty() || station.getContainingLocation() == null) {
			return false;
		}
		Industry industry = Misc.getStationIndustry(target);
		if (industry != null && (industry.isBuilding() || !industry.isFunctional())) return false;
		return true;
	}

	protected String describeBombardTargets(MarketAPI target) {
		List<Industry> targets = MarketCMD.getTacticalBombardmentTargets(target);
		if (targets == null || targets.isEmpty()) return "no tactical industries";
		int dur = MarketCMD.getBombardDisruptDuration();
		StringBuilder sb = new StringBuilder();
		int shown = 0;
		for (int i = 0; i < targets.size(); i++) {
			Industry industry = targets.get(i);
			if (industry.getDisruptedDays() >= dur * 0.8f) continue;
			if (shown > 0) sb.append(", ");
			sb.append(industry.getCurrentName());
			shown++;
		}
		if (shown == 0) return "no tactical industries";
		return sb.toString();
	}

	protected void fail(String reason) {
		failed = true;
		succeeded = false;
		outcome = describeFailure(targetPlanetName(), attackerFactionName(), reason);
		AntebellumModPlugin.log.info("Antebellum: " + outcome);
		postMessage(outcome, true);
	}

	protected String targetPlanetName() {
		MarketAPI target = market(targetId);
		if (target != null && target.getName() != null) return target.getName();
		return targetId != null ? targetId : "unknown planet";
	}

	public static String spawnFailure(String targetKey, String factionId, String reason) {
		String planet = targetKey != null ? targetKey : "unknown planet";
		MarketAPI target = findMarket(targetKey);
		if (target != null && target.getName() != null) planet = target.getName();
		String message = describeFailure(planet, factionDisplayName(factionId), reason);
		AntebellumModPlugin.log.info("Antebellum: " + message);
		return message;
	}

	public static String describeFailure(String planet, String faction, String reason) {
		return "Invasion failed at " + planet + ", invading faction " + faction + ": " + reason;
	}

	protected static String factionDisplayName(String factionId) {
		if (factionId == null) return "unknown faction";
		FactionAPI faction = Global.getSector().getFaction(factionId);
		return faction != null ? faction.getDisplayName() : factionId;
	}

	protected void finishFleets(MarketAPI source) {
		phase = Phase.RETURN;
		if (fleetAlive(attacker) && !attacker.isEmpty()) {
			giveReturnAssignments(source, true);
		} else {
			completeReturn();
		}
	}

	protected void completeReturn() {
		phase = Phase.DONE;
		maybeFinish();
	}

	protected void abortBecauseWarEnded() {
		if (done) return;
		outcome = describeFailure(targetPlanetName(), attackerFactionName(), "War ended; invasion cancelled.");
		AntebellumModPlugin.log.info("Antebellum: " + outcome);
		despawnFleet(attacker);
		despawnFleet(defender);
		attacker = null;
		defender = null;
		done = true;
		Global.getSector().getMemoryWithoutUpdate().unset(MEM_ACTIVE);
	}

	protected void maybeFinish() {
		if (phase != Phase.DONE) return;
		if (fleetAlive(defender)) return;
		done = true;
		if (!anyMissionRunning()) {
			Global.getSector().getMemoryWithoutUpdate().unset(MEM_ACTIVE);
		}
	}

	protected boolean anyMissionRunning() {
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWInvasionMission && script != this && !script.isDone()) return true;
		}
		return false;
	}

	protected boolean travelNeedsOrder(MarketAPI target) {
		if (!fleetAlive(attacker) || attacker.getBattle() != null || target == null) return false;
		holdMissionCourse(attacker);
		ignoreInterdictionRetreat();
		if (isResupplying(attacker)) return false;
		SectorEntityToken destination = target.getPrimaryEntity();
		if (stationCanFight(target)) {
			CampaignFleetAPI station = Misc.getStationFleet(target);
			if (station != null) destination = station;
		}
		return !assignmentIs(attacker, FleetAssignment.GO_TO_LOCATION, destination);
	}

	protected boolean inStationRange(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || !stationCanFight(target)) return false;
		CampaignFleetAPI station = Misc.getStationFleet(target);
		if (station == null || fleet.getContainingLocation() != station.getContainingLocation()) return false;
		float reach = station.getRadius() + fleet.getRadius();
		return Misc.getDistance(fleet, station) <= reach;
	}

	protected boolean inPlanetRange(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || target.getPrimaryEntity() == null) return false;
		SectorEntityToken planet = target.getPrimaryEntity();
		if (fleet.getContainingLocation() != planet.getContainingLocation()) return false;
		float reach = planet.getRadius() + fleet.getRadius();
		return Misc.getDistance(fleet, planet) <= reach;
	}

	protected boolean holdingPlanet(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || target.getPrimaryEntity() == null) return false;
		SectorEntityToken planet = target.getPrimaryEntity();
		if (fleet.getContainingLocation() != planet.getContainingLocation()) return false;
		float hold = planet.getRadius() + fleet.getRadius() + HOLD_MARGIN;
		return Misc.getDistance(fleet, planet) <= hold;
	}

	protected boolean fleetAlive(CampaignFleetAPI fleet) {
		return fleet != null && fleet.isAlive() && fleet.getContainingLocation() != null && !fleet.isDespawning();
	}

	protected void despawnFleet(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		try {
			if (fleet.getContainingLocation() != null) Misc.fadeAndExpire(fleet);
			else fleet.despawn();
		} catch (Exception e) {
			fleet.despawn();
		}
	}

	protected MarketAPI market(String id) {
		return Global.getSector().getEconomy().getMarket(id);
	}

	protected static MarketAPI findMarket(String key) {
		if (key == null || key.length() == 0) return null;
		MarketAPI market = Global.getSector().getEconomy().getMarket(key);
		if (market != null) return market;
		SectorEntityToken entity = Global.getSector().getEntityById(key);
		if (entity != null && entity.getMarket() != null) return entity.getMarket();
		return null;
	}

	protected String nameOf(String marketId) {
		MarketAPI found = market(marketId);
		return found != null ? found.getName() : marketId;
	}

	protected String attackerFactionName() {
		return factionDisplayName(attackerFactionId);
	}

	protected void postMessage(String text, boolean negative) {
		MessageIntel intel = new MessageIntel(text, negative ? Misc.getNegativeHighlightColor() : Misc.getHighlightColor());
		intel.setIcon(Global.getSettings().getSpriteName("events", "ante_saw_balance"));
		Global.getSector().getIntelManager().addIntel(intel);
	}

	public String getOutcome() {
		return outcome;
	}
}
