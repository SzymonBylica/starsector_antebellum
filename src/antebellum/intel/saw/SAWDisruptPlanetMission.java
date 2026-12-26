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
import com.fs.starfarer.api.campaign.ai.TacticalModulePlugin;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3;
import com.fs.starfarer.api.impl.campaign.fleets.FleetParamsV3;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.ids.Industries;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.impl.campaign.intel.group.FleetGroupIntel;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;
import antebellum.intel.saw.SAWDisruptPlanetPairs.ResolveResult;

/**
 * First Second AI War combat mission: an attacking task force musters at the source world, travels to the
 * target, and raids an industry or the starport. Patterns follow vanilla {@link FleetGroupIntel} abort
 * fractions, Persean League raid prep, {@code FGRaidAction.performRaid}, and {@link MarketCMD#doIndustryRaid}.
 */
public class SAWDisruptPlanetMission implements EveryFrameScript {

	/**
	 * Attacker combat fleet points. Vanilla random sector fleets: trade escorts about 10-30 combat FP
	 * ({@code EconomyFleetRouteManager}), fast/combat/heavy patrols about 16-90 FP ({@code PatrolFleetManager}).
	 * Vanilla Persean League crisis: Grand Armada is FleetCreatorMission difficulty 10 (HUGE); other blockade
	 * war fleets are often difficulty 5 (LARGE). FleetGroupIntel treats difficulty as ~50 strength per point.
	 * Attacker combat FP is rolled: 30% 70, 40% 80, 30% 90. The three Valkyries are added after
	 * the combat fleet is created, so they are not counted inside that combat FP.
	 * Biggest defender is 70, weaker 55, picket 45.
	 */
	public static final float ATTACKER_COMBAT_FP_LOW = 70f;
	public static final float ATTACKER_COMBAT_FP_MID = 80f;
	public static final float ATTACKER_COMBAT_FP_HIGH = 90f;
	public static final float BIGGEST_COMBAT_FP = 70f;
	public static final float PICKET_COMBAT_FP = 45f;
	public static final float WEAKER_COMBAT_FP = 55f;
	public static final int ATTACKER_TRANSPORTS = 3;
	public static final String TRANSPORT_VARIANT = "valkyrie_Elite";

	/** Muster wait. Shortened to 2 days for playtesting. */
	public static final float PREP_DAYS = 2f;
	/** Time the attacker must remain at the planet before the industry raid resolves. */
	public static final float RAID_DAYS = 2f;
	/**
	 * Extra distance past planet radius plus fleet radius that still counts as holding the raid.
	 * A normal fleet orbit sits outside the contact distance that starts the raid.
	 */
	public static final float RAID_HOLD_MARGIN = 400f;
	public static final float DEFENDER_LIFETIME_DAYS = 60f;
	/**
	 * Vanilla {@code ORBIT_AGGRESSIVE} sets pursue detection range to 250. The public fleet AI
	 * has no setter, and the assignment AI writes that range again every tick. The mission
	 * cancels a defender pursuit whose target is farther than this reduced range.
	 */
	public static final float VANILLA_DEFENDER_PURSUE_RANGE = 250f;
	public static final float DEFENDER_PURSUE_RANGE = 175f;
	/** Vanilla FleetGroupIntel: a fleet or group abort when remaining FP drops to this fraction. */
	public static final float MOSTLY_DESTROYED_FRACTION = 0.33f;
	/** Smallest inhabited colony size in this sector. Size 3 awards {@link #VICTORY_POINTS_SMALL}. */
	public static final int MARKET_SIZE_SMALL = 3;
	/** Largest market size in this sector (Chicomoztoc). Size 8 awards {@link #VICTORY_POINTS_LARGE}. */
	public static final int MARKET_SIZE_LARGE = 8;
	public static final int VICTORY_POINTS_SMALL = 10;
	public static final int VICTORY_POINTS_LARGE = 25;

	public static final String MEM_ATTACKER = "$ante_saw_disruptAttacker";
	public static final String MEM_DEFENDER = "$ante_saw_disruptDefender";
	public static final String MEM_ACTIVE = "$ante_saw_disruptActive";

	protected enum Phase {
		PREP,
		TRAVEL,
		RAID,
		RETURN,
		DONE,
	}

	protected enum DefenderRoll {
		SAME,
		WEAKER,
		PICKET,
	}

	protected int pairIndex;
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
	protected long raidStartTimestamp;
	protected boolean raidAttempted;
	protected boolean succeeded;
	protected boolean failed;
	protected String outcome;
	protected boolean done;

	public static String spawn(int pairIndex) {
		ResolveResult resolved = SAWDisruptPlanetPairs.resolve(pairIndex);
		if (!resolved.ok) return spawnFailure(pairIndex, resolved.error);
		if (!SecondAIWar.isActive()) {
			return spawnFailure(pairIndex, "The Second AI War event is not running. Use AnteWarStart first.");
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			return spawnFailure(pairIndex, SAWCeasefire.BLOCK_MESSAGE);
		}
		if (isPairActive(pairIndex)) {
			return spawnFailure(pairIndex, "A disrupt mission is already active for that pair.");
		}

		SAWDisruptPlanetMission mission = new SAWDisruptPlanetMission();
		String error = mission.begin(resolved);
		if (error != null) return spawnFailure(pairIndex, error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	public static boolean isPairActive(int pairIndex) {
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof SAWDisruptPlanetMission) || script.isDone()) continue;
			if (((SAWDisruptPlanetMission) script).pairIndex == pairIndex) return true;
		}
		return false;
	}

	public static void abortAll() {
		List<EveryFrameScript> copy = new ArrayList<>(Global.getSector().getScripts());
		for (EveryFrameScript script : copy) {
			if (script instanceof SAWDisruptPlanetMission) {
				((SAWDisruptPlanetMission) script).abortBecauseWarEnded();
			}
		}
	}

	protected String begin(ResolveResult resolved) {
		pairIndex = resolved.pairIndex;
		sourceId = resolved.source.getId();
		targetId = resolved.target.getId();
		attackerFactionId = resolved.attackerFactionId;
		defenderFactionId = resolved.target.getFactionId();

		attackerCombatFP = rollAttackerCombatFP();
		attacker = createWarFleet(resolved.source, attackerFactionId, attackerCombatFP, FleetTypes.TASK_FORCE, -1);
		if (attacker == null) return "Failed to create the attacking fleet at " + resolved.source.getName() + ".";
		addRaidTransports(attacker);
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
		configureAttacker(attacker, resolved.source, resolved.target);
		configureDefender(defender, resolved.target);

		startTimestamp = Global.getSector().getClock().getTimestamp();
		defenderSpawnTimestamp = startTimestamp;
		phase = Phase.PREP;
		givePrepAssignments(resolved.source);

		Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		AntebellumModPlugin.log.info("Antebellum: disrupt-planet spawned " + factionDisplayName(attackerFactionId)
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
		return attackerName + " disrupt-planet: " + sourceName + " -> " + targetName
				+ ". Attacker " + (int) attackerSpawnFP + " FP after transports ("
				+ (int) attackerCombatFP + " combat FP + " + ATTACKER_TRANSPORTS + " Valkyries). Defender "
				+ defenderRoll.name().toLowerCase() + " (" + (int) defenderCombatFP + " combat FP). "
				+ "Prep " + (int) PREP_DAYS + " days, then raid for " + (int) RAID_DAYS
				+ " days. Success: " + victoryPointsFor(target)
				+ " balance points toward " + attackerName + ".";
	}

	protected DefenderRoll rollDefender() {
		float r = new Random().nextFloat();
		if (r < 0.20f) return DefenderRoll.SAME;
		if (r < 0.60f) return DefenderRoll.WEAKER;
		return DefenderRoll.PICKET;
	}

	/** 30% 70 combat FP, 40% 80, 30% 90. */
	public static float rollAttackerCombatFP() {
		float r = new Random().nextFloat();
		if (r < 0.30f) return ATTACKER_COMBAT_FP_LOW;
		if (r < 0.70f) return ATTACKER_COMBAT_FP_MID;
		return ATTACKER_COMBAT_FP_HIGH;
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

	protected void addRaidTransports(CampaignFleetAPI fleet) {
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

	protected void configureAttacker(CampaignFleetAPI fleet, MarketAPI source, MarketAPI target) {
		// getNameWithFaction() already prefixes the faction, so the stored name must not repeat it.
		fleet.setName("Disruption Force");
		fleet.getMemoryWithoutUpdate().set(MEM_ATTACKER, true);
		makeHostileTo(fleet, target.getFactionId());
		avoidStation(fleet, target);
		holdMissionCourse(fleet);
	}

	protected void configureDefender(CampaignFleetAPI fleet, MarketAPI target) {
		fleet.setName(target.getName() + (defenderRoll == DefenderRoll.PICKET ? " Defense Picket" : " Defense Fleet"));
		fleet.getMemoryWithoutUpdate().set(MEM_DEFENDER, true);
		makeHostileTo(fleet, attackerFactionId);
		holdMissionCourse(fleet);
		giveDefenderOrbit(fleet, target);
	}

	/**
	 * War fleets are eligible for military response and sensor-ghost intercepts, both of which
	 * insert PATROL_SYSTEM. Keep these fleets on the raid until it ends.
	 */
	protected void holdMissionCourse(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_FLEET_DO_NOT_GET_SIDETRACKED, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_BUSY, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_NO_MILITARY_RESPONSE, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_NOT_CHASING_GHOST, true);
	}

	protected void giveDefenderOrbit(CampaignFleetAPI fleet, MarketAPI target) {
		if (fleet == null || target == null || target.getPrimaryEntity() == null) return;
		SectorEntityToken planet = target.getPrimaryEntity();
		fleet.clearAssignments();
		fleet.addAssignment(FleetAssignment.ORBIT_AGGRESSIVE, planet, DEFENDER_LIFETIME_DAYS,
				"defending " + target.getName());
		// Do not call setCircularOrbit. That installs a planet CircularOrbit, which teleports the
		// fleet onto the circle every tick while the fleet AI is still flying at burn speed.
		// ORBIT_AGGRESSIVE lets the fleet AI create a normal CircularFleetOrbit.
		clearPlanetOrbit(fleet);
	}

	/**
	 * {@link SectorEntityToken#setCircularOrbit} builds a planet orbit. {@code getCircularOrbitPeriod()}
	 * is non-zero only for that kind of orbit; a fleet orbit reports 0. The fleet AI will not replace
	 * an existing orbit whose focus is already the assignment target, so a leftover planet orbit has
	 * to be cleared here.
	 */
	protected void clearPlanetOrbit(CampaignFleetAPI fleet) {
		if (fleet == null || fleet.getOrbit() == null) return;
		if (fleet.getCircularOrbitPeriod() <= 0f) return;
		fleet.setOrbit(null);
		if (fleet.getVelocity() != null) fleet.getVelocity().set(0f, 0f);
	}

	/**
	 * Fight the mission's enemy faction. Do not force hostility to the player: a fleet of a
	 * faction the player is friendly with stays non-hostile, matching that faction relation.
	 */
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

	/**
	 * Ask the attacker not to pick a fight with the orbital station. Station AI can still engage.
	 * NPC {@link MarketCMD#doIndustryRaid} does not require the station to be destroyed first.
	 */
	protected void avoidStation(CampaignFleetAPI fleet, MarketAPI target) {
		if (fleet == null || fleet.getAI() == null || target == null) return;
		CampaignFleetAPI station = Misc.getStationFleet(target);
		if (station != null) {
			fleet.getAI().doNotAttack(station, 2f);
		}
		SectorEntityToken stationEntity = Misc.getStationEntity(target, fleet);
		if (stationEntity != null && stationEntity != station) {
			fleet.getAI().doNotAttack(stationEntity, 2f);
		}
	}

	protected void givePrepAssignments(MarketAPI source) {
		if (attacker == null || source == null || source.getPrimaryEntity() == null) return;
		float left = PREP_DAYS - Global.getSector().getClock().getElapsedDaysSince(startTimestamp);
		if (left < 0.2f) left = 0.2f;
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		attacker.addAssignment(FleetAssignment.ORBIT_PASSIVE, source.getPrimaryEntity(), left,
				"preparing to raid " + nameOf(targetId));
	}

	protected void giveTravelAssignments(MarketAPI target) {
		if (attacker == null || target == null || target.getPrimaryEntity() == null) return;
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		attacker.addAssignment(FleetAssignment.GO_TO_LOCATION, target.getPrimaryEntity(), 1000f,
				"traveling to " + target.getName());
	}

	protected void giveRaidHold(MarketAPI target) {
		if (attacker == null || target == null || target.getPrimaryEntity() == null) return;
		attacker.clearAssignments();
		holdMissionCourse(attacker);
		// ORBIT_AGGRESSIVE sets pursue range to 250, so the raiding fleet leaves the planet to chase
		// nearby hostile patrols. ORBIT_PASSIVE keeps pursue range at 0. The fleet still fights if attacked.
		attacker.addAssignment(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity(), RAID_DAYS + 1f,
				"Raiding " + target.getName());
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
		tickDefender(days);

		MarketAPI source = market(sourceId);
		MarketAPI target = market(targetId);
		if (!marketPresent(source) || !marketPresent(target)) {
			endBecauseMarketsGone(source, target);
			return;
		}
		if (phase != Phase.DONE && phase != Phase.RETURN
				&& defenderFactionId != null && !defenderFactionId.equals(target.getFactionId())) {
			fail(target.getName() + " is no longer a valid target.");
			finishFleets(source);
			return;
		}

		if (phase != Phase.DONE && phase != Phase.RETURN) {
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

		avoidStation(attacker, target);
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
			if (inRaidRange(attacker, target)) {
				beginRaid(target);
			} else if (attackerNeedsOrder(FleetAssignment.GO_TO_LOCATION, target.getPrimaryEntity())) {
				giveTravelAssignments(target);
			}
			break;
		case RAID:
			if (!holdingRaid(attacker, target)) {
				fail("The attacking fleet was driven off " + target.getName() + ".");
				finishFleets(source);
				return;
			}
			if (attackerNeedsOrder(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
				giveRaidHold(target);
			}
			if (Global.getSector().getClock().getElapsedDaysSince(raidStartTimestamp) >= RAID_DAYS) {
				attemptRaid(target, source);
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

	/**
	 * Keep the aggressive orbit, but drop a pursuit once the target is outside the reduced range.
	 * The assignment AI would otherwise start that pursuit at the vanilla 250 range.
	 */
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

	protected void beginRaid(MarketAPI target) {
		phase = Phase.RAID;
		raidStartTimestamp = Global.getSector().getClock().getTimestamp();
		giveRaidHold(target);
	}

	protected void attemptRaid(MarketAPI target, MarketAPI source) {
		if (raidAttempted) return;
		raidAttempted = true;

		if (defenderFactionId == null || !defenderFactionId.equals(target.getFactionId())) {
			fail(target.getName() + " is no longer a valid target.");
			phase = Phase.RETURN;
			giveReturnAssignments(source, true);
			return;
		}

		Industry raidTarget = pickRaidIndustry(target);
		if (raidTarget == null) {
			fail("No industry or starport on " + target.getName() + " could be raided.");
			phase = Phase.RETURN;
			giveReturnAssignments(source, true);
			return;
		}

		float raidStr = MarketCMD.getRaidStr(attacker);
		float durMult = Global.getSettings().getFloat("punitiveExpeditionDisruptDurationMult");
		FactionAPI faction = Global.getSector().getFaction(attackerFactionId);
		boolean disrupted = new MarketCMD(target.getPrimaryEntity()).doIndustryRaid(faction, raidStr, raidTarget, durMult);
		if (!disrupted) {
			fail("The raid on " + target.getName() + " failed to disrupt " + raidTarget.getCurrentName()
					+ " (raid strength " + (int) raidStr + ").");
			phase = Phase.RETURN;
			giveReturnAssignments(source, true);
			return;
		}

		float days = disruptDays(raidTarget);
		raidTarget.setDisrupted(days);
		String duration = describeDuration(days, isPort(raidTarget));

		succeeded = true;
		outcome = attackerFactionName() + " disrupted " + raidTarget.getCurrentName()
				+ " at " + target.getName() + ".";
		AntebellumModPlugin.log.info("Antebellum: disrupt-planet " + outcome
				+ " Disruption lasts " + duration + ".");
		boolean scored = SAWWarScoreListener.scoreDisruptRaid(target, raidTarget);
		if (scored) {
			awardVictoryPoints(target, raidTarget, duration);
			postMessage(outcome + " " + attackerFactionName() + " gains " + victoryPointsFor(target)
					+ " war-balance points.", false);
		} else {
			postMessage(outcome + " No mission points: " + raidTarget.getCurrentName()
					+ " at " + target.getName() + " was already raided this war.", false);
		}
		phase = Phase.RETURN;
		giveReturnAssignments(source, true);
	}

	/** True when at least one raidable industry on this market has not already awarded points this war. */
	public static boolean hasUnscoredRaidIndustry(MarketAPI market) {
		return pickRaidIndustry(market) != null;
	}

	/**
	 * Even chance between the port and one other functional industry when both exist.
	 * A disrupted industry is used only when no undisrupted choice remains.
	 * An industry that already awarded raid points this war is skipped.
	 */
	protected static Industry pickRaidIndustry(MarketAPI market) {
		Industry picked = pickRaidIndustry(market, true);
		if (picked != null) return picked;
		return pickRaidIndustry(market, false);
	}

	protected static Industry pickRaidIndustry(MarketAPI market, boolean functionalOnly) {
		Random random = new Random();
		Industry port = findPort(market, functionalOnly);
		List<Industry> others = otherRaidIndustries(market, functionalOnly);
		if (port != null && !others.isEmpty()) {
			if (random.nextBoolean()) return port;
			return others.get(random.nextInt(others.size()));
		}
		if (port != null) return port;
		if (!others.isEmpty()) return others.get(random.nextInt(others.size()));
		return null;
	}

	protected static Industry findPort(MarketAPI market, boolean functionalOnly) {
		Industry spaceport = firstRaidIndustry(market, Industries.SPACEPORT, functionalOnly);
		if (spaceport != null) return spaceport;
		Industry megaport = firstRaidIndustry(market, Industries.MEGAPORT, functionalOnly);
		if (megaport != null) return megaport;
		for (Industry industry : market.getIndustries()) {
			if (isPort(industry) && usableRaidIndustry(industry, functionalOnly)) return industry;
		}
		return null;
	}

	protected static List<Industry> otherRaidIndustries(MarketAPI market, boolean functionalOnly) {
		List<Industry> others = new ArrayList<Industry>();
		for (Industry industry : market.getIndustries()) {
			if (isPort(industry)) continue;
			if (usableRaidIndustry(industry, functionalOnly)) others.add(industry);
		}
		return others;
	}

	protected static Industry firstRaidIndustry(MarketAPI market, String id, boolean functionalOnly) {
		if (!market.hasIndustry(id)) return null;
		Industry industry = market.getIndustry(id);
		return usableRaidIndustry(industry, functionalOnly) ? industry : null;
	}

	protected static boolean usableRaidIndustry(Industry industry, boolean functionalOnly) {
		if (industry == null || !industry.canBeDisrupted()) return false;
		if (industry.getSpec() != null) {
			if (industry.getSpec().hasTag(Industries.TAG_STATION)) return false;
			if (industry.getSpec().hasTag(Industries.TAG_COMMAND)) return false;
		}
		if (Industries.POPULATION.equals(industry.getId())) return false;
		if (functionalOnly && (!industry.isFunctional() || industry.isDisrupted())) return false;
		if (industry.getMarket() != null && SAWHostileActRecord.alreadyRaided(industry.getMarket(), industry)) {
			return false;
		}
		return true;
	}

	protected static boolean isPort(Industry industry) {
		if (industry == null) return false;
		if (Industries.SPACEPORT.equals(industry.getId()) || Industries.MEGAPORT.equals(industry.getId())) return true;
		return industry.getSpec() != null && industry.getSpec().hasTag(Industries.TAG_SPACEPORT);
	}

	protected float disruptDays(Industry industry) {
		if (!isPort(industry)) return 365f;
		return 90f + new Random().nextFloat() * 90f;
	}

	protected String describeDuration(float days, boolean port) {
		int wholeDays = Math.round(days);
		if (!port) return wholeDays + " days";
		float months = days / 30f;
		return wholeDays + " days (" + String.format("%.1f", months) + " months)";
	}

	protected void awardVictoryPoints(MarketAPI target, Industry industry, String duration) {
		if (target == null || defenderFactionId == null || !defenderFactionId.equals(target.getFactionId())) return;
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		if (balance == null) return;
		int magnitude = victoryPointsFor(target);
		int points = Factions.HEGEMONY.equals(attackerFactionId) ? magnitude : -magnitude;
		String desc = attackerFactionName() + " disrupted " + industry.getCurrentName()
				+ " at " + target.getName();
		String tooltip = "A " + attackerFactionName() + " task force raided " + industry.getCurrentName()
				+ " on " + target.getName() + " for " + duration + ".";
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
	 * A missing source or target must end the raid once. Surviving attackers return when the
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
		if (pairIndex >= 0 && pairIndex < SAWDisruptPlanetPairs.PAIR_NAMES.length) {
			return SAWDisruptPlanetPairs.PAIR_NAMES[pairIndex][1];
		}
		return targetId != null ? targetId : "unknown planet";
	}

	public static String spawnFailure(int pairIndex, String reason) {
		String planet = "unknown planet";
		String faction = "unknown faction";
		if (pairIndex >= 0 && pairIndex < SAWDisruptPlanetPairs.PAIRS.length) {
			planet = SAWDisruptPlanetPairs.PAIR_NAMES[pairIndex][1];
			faction = factionDisplayName(SAWDisruptPlanetPairs.PAIR_ATTACKERS[pairIndex]);
			MarketAPI target = Global.getSector().getEconomy().getMarket(SAWDisruptPlanetPairs.PAIRS[pairIndex][1]);
			if (target != null && target.getName() != null) planet = target.getName();
		}
		String message = describeFailure(planet, faction, reason);
		AntebellumModPlugin.log.info("Antebellum: " + message);
		return message;
	}

	public static String describeFailure(String planet, String faction, String reason) {
		return "Disrupt raid failed at " + planet + ", attacking faction " + faction + ": " + reason;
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
		outcome = describeFailure(targetPlanetName(), attackerFactionName(), "War ended; disrupt raid cancelled.");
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
			if (script instanceof SAWDisruptPlanetMission && script != this && !script.isDone()) return true;
		}
		return false;
	}

	/**
	 * Same contact distance the fleet AI uses for two tokens: the attacker must be in the
	 * planet's location, and center distance must be at most planet radius plus fleet radius.
	 */
	protected boolean inRaidRange(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || target.getPrimaryEntity() == null) return false;
		SectorEntityToken planet = target.getPrimaryEntity();
		if (fleet.getContainingLocation() != planet.getContainingLocation()) return false;
		float reach = planet.getRadius() + fleet.getRadius();
		return Misc.getDistance(fleet, planet) <= reach;
	}

	/**
	 * During the raid the attacker orbits the planet, which is outside the contact distance
	 * that starts the raid. Leaving this wider hold, or leaving the system, counts as driven off.
	 */
	protected boolean holdingRaid(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || target.getPrimaryEntity() == null) return false;
		SectorEntityToken planet = target.getPrimaryEntity();
		if (fleet.getContainingLocation() != planet.getContainingLocation()) return false;
		float hold = planet.getRadius() + fleet.getRadius() + RAID_HOLD_MARGIN;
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

	/**
	 * Size 3 awards 10 and size 8 awards 25. Sizes in between are interpolated and rounded.
	 * Sizes outside that range clamp to the nearest end.
	 */
	public static int victoryPointsFor(MarketAPI market) {
		int size = market == null ? MARKET_SIZE_SMALL : market.getSize();
		if (size <= MARKET_SIZE_SMALL) return VICTORY_POINTS_SMALL;
		if (size >= MARKET_SIZE_LARGE) return VICTORY_POINTS_LARGE;
		float span = MARKET_SIZE_LARGE - MARKET_SIZE_SMALL;
		float points = VICTORY_POINTS_SMALL
				+ (size - MARKET_SIZE_SMALL) * (VICTORY_POINTS_LARGE - VICTORY_POINTS_SMALL) / span;
		return Math.round(points);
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
