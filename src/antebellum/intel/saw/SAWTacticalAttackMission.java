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
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD.BombardType;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;
import antebellum.intel.saw.SAWDisruptPlanetPairs.ResolveResult;

/**
 * Second AI War tactical attack. The fleet musters, travels to the planet, and fights the
 * orbital station only when that station is actually there. Bombardment uses vanilla
 * {@link MarketCMD#doBombardment} tactical effects, and only after the attacker is holding the planet.
 */
public class SAWTacticalAttackMission implements EveryFrameScript {

	/**
	 * Normal tactical attackers: 190 / 220 / 240. Heavy attackers, used for Culann and Ragnar Complex:
	 * 260 / 290 / 320. Same 30/40/30 chances as the raid roll. Valkyries stay at 3.
	 */
	public static final float NORMAL_ATTACKER_FP_LOW = 190f;
	public static final float NORMAL_ATTACKER_FP_MID = 220f;
	public static final float NORMAL_ATTACKER_FP_HIGH = 240f;
	public static final float HEAVY_ATTACKER_FP_LOW = 260f;
	public static final float HEAVY_ATTACKER_FP_MID = 290f;
	public static final float HEAVY_ATTACKER_FP_HIGH = 320f;
	/**
	 * Tactical defenders are weaker than twice the raid defenders, because the station is part of the fight.
	 * Same 20/40/40 roll as raids: biggest 100, weaker 70, picket 50.
	 */
	public static final float BIGGEST_COMBAT_FP = 100f;
	public static final float WEAKER_COMBAT_FP = 70f;
	public static final float PICKET_COMBAT_FP = 50f;
	/** After the station fight, or on arrival if there is no station, bombard at half spawn strength. */
	public static final float BOMBARD_STRENGTH_FRACTION = 0.5f;

	public static final float PREP_DAYS = SAWDisruptPlanetMission.PREP_DAYS;
	public static final float BOMBARD_DAYS = SAWDisruptPlanetMission.RAID_DAYS;
	public static final float BOMBARD_HOLD_MARGIN = SAWDisruptPlanetMission.RAID_HOLD_MARGIN;
	public static final float DEFENDER_LIFETIME_DAYS = SAWDisruptPlanetMission.DEFENDER_LIFETIME_DAYS;
	public static final float DEFENDER_PURSUE_RANGE = SAWDisruptPlanetMission.DEFENDER_PURSUE_RANGE;
	public static final float MOSTLY_DESTROYED_FRACTION = SAWDisruptPlanetMission.MOSTLY_DESTROYED_FRACTION;
	public static final int ATTACKER_TRANSPORTS = SAWDisruptPlanetMission.ATTACKER_TRANSPORTS;
	public static final String TRANSPORT_VARIANT = SAWDisruptPlanetMission.TRANSPORT_VARIANT;

	public static final String MEM_ATTACKER = "$ante_saw_tacticalAttacker";
	public static final String MEM_DEFENDER = "$ante_saw_tacticalDefender";
	public static final String MEM_ACTIVE = "$ante_saw_tacticalActive";

	protected enum Phase {
		PREP,
		TRAVEL,
		STATION,
		BOMBARD,
		RETURN,
		DONE,
	}

	protected enum DefenderRoll {
		SAME,
		WEAKER,
		PICKET,
	}

	protected int targetIndex;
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
	protected boolean stationFightStarted;
	protected boolean bombardAttempted;
	protected boolean succeeded;
	protected boolean failed;
	protected String outcome;
	protected boolean done;

	public static String spawn(int targetIndex) {
		ResolveResult resolved = SAWTacticalAttackTargets.resolve(targetIndex);
		if (!resolved.ok) return spawnFailure(targetIndex, resolved.error);
		if (!SecondAIWar.isActive()) {
			return spawnFailure(targetIndex, "The Second AI War event is not running. Use AnteWarStart first.");
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			return spawnFailure(targetIndex, SAWCeasefire.BLOCK_MESSAGE);
		}
		if (isTargetActive(targetIndex)) {
			return spawnFailure(targetIndex, "A tactical attack is already active for that target.");
		}

		SAWTacticalAttackMission mission = new SAWTacticalAttackMission();
		String error = mission.begin(resolved);
		if (error != null) return spawnFailure(targetIndex, error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	public static boolean isTargetActive(int targetIndex) {
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof SAWTacticalAttackMission) || script.isDone()) continue;
			if (((SAWTacticalAttackMission) script).targetIndex == targetIndex) return true;
		}
		return false;
	}

	public static void abortAll() {
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(Global.getSector().getScripts());
		for (EveryFrameScript script : copy) {
			if (script instanceof SAWTacticalAttackMission) {
				((SAWTacticalAttackMission) script).abortBecauseWarEnded();
			}
		}
	}

	/** Raid points for this market size, doubled. Size 3 is 20, size 6 is 38, size 8 is 50. */
	public static int victoryPointsFor(MarketAPI market) {
		return SAWDisruptPlanetMission.victoryPointsFor(market) * 2;
	}

	/**
	 * Tibicena and Nachiketa use the normal roll. Culann and Ragnar Complex use the heavy roll.
	 * Same 30/40/30 chances. Valkyries are added separately.
	 */
	public static float attackerCombatFPFor(String targetId) {
		float raidRoll = SAWDisruptPlanetMission.rollAttackerCombatFP();
		boolean heavy = "culann".equals(targetId) || "ragnar_complex".equals(targetId);
		if (raidRoll <= SAWDisruptPlanetMission.ATTACKER_COMBAT_FP_LOW) {
			return heavy ? HEAVY_ATTACKER_FP_LOW : NORMAL_ATTACKER_FP_LOW;
		}
		if (raidRoll <= SAWDisruptPlanetMission.ATTACKER_COMBAT_FP_MID) {
			return heavy ? HEAVY_ATTACKER_FP_MID : NORMAL_ATTACKER_FP_MID;
		}
		return heavy ? HEAVY_ATTACKER_FP_HIGH : NORMAL_ATTACKER_FP_HIGH;
	}

	protected String begin(ResolveResult resolved) {
		targetIndex = resolved.pairIndex;
		sourceId = resolved.source.getId();
		targetId = resolved.target.getId();
		attackerFactionId = resolved.attackerFactionId;
		defenderFactionId = resolved.target.getFactionId();

		attackerCombatFP = attackerCombatFPFor(targetId);
		attacker = createWarFleet(resolved.source, attackerFactionId, attackerCombatFP, FleetTypes.TASK_FORCE, -1);
		if (attacker == null) return "Failed to create the attacking fleet at " + resolved.source.getName() + ".";
		addTransports(attacker);
		attackerSpawnFP = Math.max(1f, attacker.getFleetPoints());

		defenderRoll = rollDefender();
		if (defenderRoll == DefenderRoll.SAME) defenderCombatFP = BIGGEST_COMBAT_FP;
		else if (defenderRoll == DefenderRoll.WEAKER) defenderCombatFP = WEAKER_COMBAT_FP;
		else defenderCombatFP = PICKET_COMBAT_FP;

		String defenderType = defenderRoll == DefenderRoll.PICKET ? FleetTypes.PATROL_SMALL : FleetTypes.PATROL_LARGE;
		int maxShipSize = defenderRoll == DefenderRoll.PICKET ? 2 : -1;
		defender = createWarFleet(resolved.target, defenderFactionId, defenderCombatFP, defenderType, maxShipSize);
		if (defender == null) {
			despawnFleet(attacker);
			return "Failed to create the defending fleet at " + resolved.target.getName() + ".";
		}

		placeAt(attacker, resolved.source.getPrimaryEntity(), 80f);
		placeAt(defender, resolved.target.getPrimaryEntity(), 120f);
		configureAttacker(attacker, resolved.target);
		configureDefender(defender, resolved.target);

		startTimestamp = Global.getSector().getClock().getTimestamp();
		defenderSpawnTimestamp = startTimestamp;
		phase = Phase.PREP;
		givePrepAssignments(resolved.source);

		Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		AntebellumModPlugin.log.info("Antebellum: tactical-attack spawned " + factionDisplayName(attackerFactionId)
				+ " " + resolved.source.getName() + " -> "
				+ resolved.target.getName() + " attackerCombatFP=" + (int) attackerCombatFP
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
		FactionAPI attackerFaction = Global.getSector().getFaction(attackerFactionId);
		String attackerName = attackerFaction != null ? attackerFaction.getDisplayName() : attackerFactionId;
		return attackerName + " tactical attack: " + sourceName + " -> " + targetName
				+ ". Attacker " + (int) attackerSpawnFP + " FP after transports ("
				+ (int) attackerCombatFP + " combat FP + " + ATTACKER_TRANSPORTS + " Valkyries). Defender "
				+ defenderRoll.name().toLowerCase() + " (" + (int) defenderCombatFP + " combat FP). "
				+ "Prep " + (int) PREP_DAYS + " days, then station fight if a station is present, then bombard. "
				+ "Success: " + victoryPointsFor(target) + " balance points toward " + attackerName + ".";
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
		for (int i = 0; i < ATTACKER_TRANSPORTS; i++) {
			FleetMemberAPI member = Global.getFactory().createFleetMember(
					com.fs.starfarer.api.fleet.FleetMemberType.SHIP, TRANSPORT_VARIANT);
			if (member != null) fleet.getFleetData().addFleetMember(member);
		}
		fleet.getFleetData().updateCargoCapacities();
		int cap = Math.round(fleet.getCargo().getMaxPersonnel());
		if (cap > 0) {
			fleet.getCargo().addMarines(Math.max(0, cap / 2 - fleet.getCargo().getMarines()));
			fleet.getCargo().addCrew(Math.max(0, cap - fleet.getCargo().getCrew() - fleet.getCargo().getMarines()));
		}
		fleet.forceSync();
	}

	protected void placeAt(CampaignFleetAPI fleet, SectorEntityToken around, float offset) {
		around.getContainingLocation().spawnFleet(around, offset, 0f, fleet);
	}

	protected void configureAttacker(CampaignFleetAPI fleet, MarketAPI target) {
		// getNameWithFaction() already prefixes the faction, so the stored name must not repeat it.
		fleet.setName("Tactical Attack Force");
		fleet.getMemoryWithoutUpdate().set(MEM_ATTACKER, true);
		makeHostileTo(fleet, target.getFactionId());
		holdMissionCourse(fleet);
	}

	protected void configureDefender(CampaignFleetAPI fleet, MarketAPI target) {
		fleet.setName(target.getName() + (defenderRoll == DefenderRoll.PICKET ? " Defense Picket" : " Defense Fleet"));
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

	/**
	 * A charging interdiction pulse makes the vanilla IPReactionScript call
	 * NavigationModulePlugin.avoidLocation, which steers the fleet out of the pulse.
	 * Clear that retreat so the attacker keeps going to the station. Combat still happens if attacked.
	 */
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
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_HOSTILE + "_ante_saw_disrupt");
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
				"preparing to attack " + nameOf(targetId));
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
				"traveling to " + target.getName());
	}

	/**
	 * AI fleets engage the hidden station fleet. Attack that fleet when it is present.
	 */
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

	protected void giveReturnAssignments(MarketAPI source, boolean despawn) {
		if (!fleetAlive(attacker) || source == null || source.getPrimaryEntity() == null) {
			despawnFleet(attacker);
			return;
		}
		if (attacker.getOrbit() != null) attacker.setOrbit(null);
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		FleetAssignment assignment = despawn ? FleetAssignment.GO_TO_LOCATION_AND_DESPAWN : FleetAssignment.GO_TO_LOCATION;
		attacker.addAssignment(assignment, source.getPrimaryEntity(), 1000f,
				"returning to " + source.getName());
		if (despawn) {
			attacker.setNoAutoDespawn(Boolean.FALSE);
		}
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
		if (!marketPresent(source) || !marketPresent(target)) {
			endBecauseMarketsGone(source, target);
			return;
		}
		if (phase != Phase.DONE && phase != Phase.RETURN) {
			if (attackerFactionId != null && attackerFactionId.equals(target.getFactionId())) {
				fail(target.getName() + " is now owned by " + attackerFactionName() + ".");
				finishFleets(source);
				return;
			}
			if (!fleetAlive(attacker) || attacker.isEmpty()) {
				fail("The attacking fleet was destroyed.");
				finishFleets(source);
				return;
			}
			if (attacker.getFleetPoints() <= attackerSpawnFP * MOSTLY_DESTROYED_FRACTION) {
				fail("The attacking fleet was mostly destroyed.");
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
				fail("The attacking fleet was driven off " + target.getName() + ".");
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
				fail("The attacking fleet was driven off " + target.getName() + ".");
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
		case RETURN:
			if (SAWFleetDespawn.finished(attacker)) {
				completeReturn();
			} else if (!marketPresent(source)) {
				despawnFleet(attacker);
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
		MarketAPI defended = market(targetId);
		if (!marketPresent(defended)) {
			despawnFleet(defender);
			defender = null;
			return;
		}
		if (Global.getSector().getClock().getElapsedDaysSince(defenderSpawnTimestamp) >= DEFENDER_LIFETIME_DAYS) {
			SAWFleetDespawn.into(defender, defended.getPrimaryEntity());
			defender = null;
			return;
		}
		MarketAPI target = defended;
		if (defender.getBattle() != null) return;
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
			AntebellumModPlugin.log.info("Antebellum: tactical-attack engaging station at " + target.getName());
			return;
		}
		stationFightStarted = false;
		AntebellumModPlugin.log.info("Antebellum: tactical-attack found no fighting station at " + target.getName()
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
			fail("The attacking fleet was below half its spawn strength ("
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
		if (attackerFactionId != null && attackerFactionId.equals(target.getFactionId())) {
			fail(target.getName() + " is now owned by " + attackerFactionName() + ".");
			phase = Phase.RETURN;
			giveReturnAssignments(source, true);
			return;
		}

		String hit = describeBombardTargets(target);
		new MarketCMD(target.getPrimaryEntity()).doBombardment(faction, BombardType.TACTICAL);
		boolean scored = SAWWarScoreListener.scoreTacticalBombardment(target);

		succeeded = true;
		String stationNote;
		if (stationFightStarted) {
			stationNote = " after defeating the station";
		} else {
			stationNote = " with no station fight";
		}
		outcome = "Tactical bombardment of " + target.getName() + stationNote + ". Disrupted " + hit + ".";
		AntebellumModPlugin.log.info("Antebellum: tactical-attack " + outcome);
		boolean validTarget = defenderFactionId != null && defenderFactionId.equals(target.getFactionId());
		if (validTarget && scored) awardVictoryPoints(target, hit);
		String pointsNote;
		if (validTarget && scored) {
			pointsNote = " " + attackerFactionName() + " gains " + victoryPointsFor(target) + " war-balance points.";
		} else if (!scored) {
			pointsNote = " No mission points: " + target.getName() + " was already bombarded this war.";
		} else {
			pointsNote = " No mission points: " + target.getName() + " is no longer a valid target.";
		}
		postMessage(outcome + pointsNote, false);
		phase = Phase.RETURN;
		giveReturnAssignments(source, true);
	}

	protected boolean strongEnoughToBombard() {
		if (!fleetAlive(attacker)) return false;
		return attacker.getFleetPoints() >= attackerSpawnFP * BOMBARD_STRENGTH_FRACTION;
	}

	/**
	 * A station is fightable only while its live station fleet is present and the station industry
	 * is finished. A missing, building, or already defeated station is not replaced with a fake fight.
	 */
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

	protected void awardVictoryPoints(MarketAPI target, String hit) {
		if (target == null || defenderFactionId == null || !defenderFactionId.equals(target.getFactionId())) return;
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		if (balance == null) return;
		int magnitude = victoryPointsFor(target);
		int points = Factions.HEGEMONY.equals(attackerFactionId) ? magnitude : -magnitude;
		String desc = attackerFactionName() + " bombarded " + target.getName();
		String tooltip = "A " + attackerFactionName() + " tactical attack bombarded " + target.getName()
				+ " and disrupted " + hit + ".";
		balance.addFactor(new SAWMissionFactor(points, desc, tooltip), null);
		balance.checkThresholds(null);
		AntebellumModPlugin.log.info("Antebellum: war score " + target.getName() + ", " + desc + " " + points
				+ SAWLog.balanceTotal() + ".");
	}

	protected void fail(String reason) {
		if (failed) return;
		failed = true;
		succeeded = false;
		outcome = describeFailure(targetPlanetName(), attackerFactionName(), reason);
		AntebellumModPlugin.log.info("Antebellum: " + outcome);
		postMessage(outcome, true);
	}

	protected boolean marketPresent(MarketAPI market) {
		return market != null && market.getPrimaryEntity() != null;
	}

	/**
	 * A missing source or target must end the attack once. Surviving attackers return when the
	 * source still exists, and despawn when it does not. A destroyed target stands the defender down.
	 */
	protected void endBecauseMarketsGone(MarketAPI source, MarketAPI target) {
		if (!succeeded) fail("Target or source market disappeared.");
		if (!marketPresent(target) && fleetAlive(defender)) {
			despawnFleet(defender);
			defender = null;
		}
		if (phase != Phase.DONE) {
			phase = Phase.RETURN;
			if (marketPresent(source) && fleetAlive(attacker) && !attacker.isEmpty()) {
				giveReturnAssignments(source, true);
			} else {
				despawnFleet(attacker);
			}
		}
		if (SAWFleetDespawn.finished(attacker) || !fleetAlive(attacker)) {
			completeReturn();
		}
		maybeFinish();
	}

	protected String targetPlanetName() {
		MarketAPI target = market(targetId);
		if (target != null && target.getName() != null) return target.getName();
		if (targetIndex >= 0 && targetIndex < SAWTacticalAttackTargets.PAIR_NAMES.length) {
			return SAWTacticalAttackTargets.PAIR_NAMES[targetIndex][1];
		}
		return targetId != null ? targetId : "unknown planet";
	}

	public static String spawnFailure(int targetIndex, String reason) {
		String planet = "unknown planet";
		String faction = "unknown faction";
		if (targetIndex >= 0 && targetIndex < SAWTacticalAttackTargets.PAIRS.length) {
			planet = SAWTacticalAttackTargets.PAIR_NAMES[targetIndex][1];
			faction = factionDisplayName(SAWTacticalAttackTargets.PAIR_ATTACKERS[targetIndex]);
			MarketAPI target = Global.getSector().getEconomy().getMarket(SAWTacticalAttackTargets.PAIRS[targetIndex][1]);
			if (target != null && target.getName() != null) planet = target.getName();
		}
		String message = describeFailure(planet, faction, reason);
		AntebellumModPlugin.log.info("Antebellum: " + message);
		return message;
	}

	public static String describeFailure(String planet, String faction, String reason) {
		return "Tactical attack failed at " + planet + ", attacking faction " + faction + ": " + reason;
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
		outcome = describeFailure(targetPlanetName(), attackerFactionName(), "War ended; tactical attack cancelled.");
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
			if (script instanceof SAWTacticalAttackMission && script != this && !script.isDone()) return true;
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
		float hold = planet.getRadius() + fleet.getRadius() + BOMBARD_HOLD_MARGIN;
		return Misc.getDistance(fleet, planet) <= hold;
	}

	protected boolean fleetAlive(CampaignFleetAPI fleet) {
		return fleet != null && fleet.isAlive() && fleet.getContainingLocation() != null && !fleet.isDespawning();
	}

	protected void despawnFleet(CampaignFleetAPI fleet) {
		SAWFleetDespawn.fade(fleet);
	}

	protected MarketAPI market(String id) {
		return Global.getSector().getEconomy().getMarket(id);
	}

	protected String nameOf(String marketId) {
		MarketAPI market = market(marketId);
		return market != null ? market.getName() : marketId;
	}

	protected String attackerFactionName() {
		FactionAPI faction = Global.getSector().getFaction(attackerFactionId);
		return faction != null ? faction.getDisplayName() : attackerFactionId;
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
