package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.ai.FleetAssignmentDataAPI;
import com.fs.starfarer.api.campaign.ai.ModularFleetAIAPI;
import com.fs.starfarer.api.campaign.ai.NavigationModulePlugin;
import com.fs.starfarer.api.campaign.ai.TacticalModulePlugin;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.econ.impl.OrbitalStation;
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
 * Special Second AI War invasion. Not on a spawn cooldown. An invasion force gathers in hyperspace
 * around the target, goes to the jump it waited at and enters through that jump, then waits at the
 * matching inner jump, then travels to the target,
 * fights the station if one is present, waits until the attacking force has won the fight
 * and is orbiting the planet, then bombards and holds the planet for the order's invasion length.
 * If that hold is uninterrupted, the market changes to the order's capture faction.
 *
 * Call {@link #spawn(Order)} for a later invasion. The pirate invasion of Tibicena is
 * {@link #spawnDebug()}, launched by devastation 500 and by the debug command. The slight-win
 * invasions are the Tri-Tachyon invasion of Raesvelg at balance 250 and the Hegemony invasion of
 * Skathi at balance 450. The other debug spawns are the Tri-Tachyon invasion of Ragnar Complex,
 * the Hegemony pacification of Eochu Bres, the Tri-Tachyon Chicomoztoc strike, and the Hegemony
 * Culann strike.
 * A pacification uses the same station fight, bombardment, and hold, then leaves ownership unchanged
 * and sends the attackers home. A nuke strike uses the same station fight and tactical bombardment,
 * then destroys the planet with the vanilla Sindria explosion instead of invading.
 * Strategic bombing uses the same travel, station fight, and tactical bombardment, then a longer
 * saturation bombardment. Success effects apply only if that saturation finishes.
 */
public class SAWInvasionMission implements EveryFrameScript {

	public static final String SIZE_LARGE = "large";
	public static final String SIZE_MEDIUM = "medium";
	public static final String SIZE_PICKET = "picket";

	public static final String DEBUG_FACTION = Factions.PIRATES;
	public static final String DEBUG_SOURCE = "kantas_den";
	public static final String DEBUG_TARGET = "tibicena";

	public static final String RAGNAR_FACTION = Factions.TRITACHYON;
	public static final String RAGNAR_SOURCE = "culann";
	public static final String RAGNAR_TARGET = "ragnar_complex";

	public static final String EOCHU_FACTION = Factions.HEGEMONY;
	public static final String EOCHU_SOURCE = "chicomoztoc";
	public static final String EOCHU_TARGET = "eochu_bres";

	public static final String AZTLAN_FACTION = Factions.TRITACHYON;
	public static final String AZTLAN_SOURCE = "culann";
	public static final String AZTLAN_TARGET = "chicomoztoc";

	public static final String CULANN_FACTION = Factions.HEGEMONY;
	public static final String CULANN_SOURCE = "chicomoztoc";
	public static final String CULANN_TARGET = "culann";

	public static final String NACHIKETA_BOMB_FACTION = Factions.TRITACHYON;
	public static final String NACHIKETA_BOMB_SOURCE = "culann";
	public static final String NACHIKETA_BOMB_TARGET = "nachiketa";

	public static final String EOCHU_BOMB_FACTION = Factions.HEGEMONY;
	public static final String EOCHU_BOMB_SOURCE = "chicomoztoc";
	public static final String EOCHU_BOMB_TARGET = "eochu_bres";

	public static final String RAESVELG_FACTION = Factions.TRITACHYON;
	public static final String RAESVELG_SOURCE = "culann";
	public static final String RAESVELG_TARGET = "raesvelg";

	public static final String SKATHI_FACTION = Factions.HEGEMONY;
	public static final String SKATHI_SOURCE = "chicomoztoc";
	public static final String SKATHI_TARGET = "skathi";

	/** Hegemony gains this on a successful Eochu Bres pacification. */
	public static final int EOCHU_SUCCESS_POINTS = 100;
	/** Tri-Tachyon gains this extra on a successful Chicomoztoc strike, on top of the location loss. */
	public static final int AZTLAN_SUCCESS_POINTS = 100;
	/** Hegemony gains this extra on a successful Culann strike, on top of the location loss. */
	public static final int CULANN_SUCCESS_POINTS = 100;
	/** Tri-Tachyon gains this extra on a successful Ragnar Complex invasion, on top of the location loss. */
	public static final int RAGNAR_SUCCESS_POINTS = 50;
	/** A failed special mission costs the attacking side this many war points. */
	public static final int SPECIAL_FAIL_POINTS = 50;
	/** Attacker gains this on a successful strategic bombing. */
	public static final int STRATEGIC_BOMBING_SUCCESS_POINTS = 150;
	/** Saturation bombardment after the tactical bombardment. Longer than the 2-day tactical hold and the 7-day invasion hold. */
	public static final float SATURATION_DAYS = 10f;
	/** Stacked bombardment glows during saturation. */
	public static final int SATURATION_VISUAL_COPIES = 3;

	/** Earlier pirate total was 450. The force is now five fleets. */
	public static final float INVASION_COMBAT_FP = 800f;
	public static final int INVASION_TRANSPORTS = 6;
	public static final int RAGNAR_TRANSPORTS = 12;
	public static final String TRANSPORT_VARIANT = SAWDisruptPlanetMission.TRANSPORT_VARIANT;

	public static final float BIGGEST_COMBAT_FP = SAWTacticalAttackMission.BIGGEST_COMBAT_FP;
	public static final float WEAKER_COMBAT_FP = SAWTacticalAttackMission.WEAKER_COMBAT_FP;
	public static final float PICKET_COMBAT_FP = SAWTacticalAttackMission.PICKET_COMBAT_FP;
	public static final float BOMBARD_STRENGTH_FRACTION = SAWTacticalAttackMission.BOMBARD_STRENGTH_FRACTION;

	public static final float PREP_DAYS = SAWDisruptPlanetMission.PREP_DAYS;
	public static final float BOMBARD_DAYS = SAWDisruptPlanetMission.RAID_DAYS;
	/** Placeholder length. The hold is meant to be lengthened after playtest. */
	public static final float INVADE_DAYS = 7f;
	/** After a successful capture, the invasion force stays at the planet before despawning there. */
	public static final float OCCUPY_DAYS = 2f;
	public static final float HOLD_MARGIN = SAWDisruptPlanetMission.RAID_HOLD_MARGIN;
	/** How far a fight may pull a fleet from the planet before the invasion hold fails. */
	public static final float FIGHT_HOLD_RANGE = 2000f;
	/**
	 * After a fight ends, fleets left outside the planet hold get this long to return.
	 * Campaign travel is about 200 map units per burn level per day. A capital-heavy
	 * invasion fleet is often burn 7 or 8, so closing a fight that ended outside the
	 * 400 hold, or outside the 2000 fight band, can take more than one day. Two days
	 * covers that return while every counted fleet is still in the target system.
	 * A counted fleet that leaves the target system, or a force that is still outside
	 * the hold when this window ends, can still fail.
	 */
	public static final float FIGHT_RETURN_DAYS = 2f;
	public static final float ESCORT_RANGE = SAWBattleMission.ESCORT_RANGE;
	public static final float DEFENDER_LIFETIME_DAYS = SAWDisruptPlanetMission.DEFENDER_LIFETIME_DAYS;
	public static final float DEFENDER_PURSUE_RANGE = SAWDisruptPlanetMission.DEFENDER_PURSUE_RANGE;
	public static final float MOSTLY_DESTROYED_FRACTION = SAWDisruptPlanetMission.MOSTLY_DESTROYED_FRACTION;
	/**
	 * After every living fleet is at the gather point, the force waits this long to form up
	 * before entering the target system.
	 */
	public static final float GATHER_WAIT_DAYS = 1f;
	/**
	 * The gather clock starts when the first living fleet arrives. After this many days the
	 * arrived force enters even if some fleets are still missing. Until then the force does
	 * not enter while most of the living force is still missing.
	 */
	public static final float GATHER_TIME_LIMIT_DAYS = 8f;
	/** Hyperspace arrival uses the same wide range as a commerce-raid jump wait. */
	public static final float GATHER_RANGE = 1500f;

	public static final String MEM_ATTACKER = "$ante_saw_invasionAttacker";
	public static final String MEM_DEFENDER = "$ante_saw_invasionDefender";
	public static final String MEM_DEFENDER_MUSTER = "$ante_saw_invasionDefenderMuster";
	public static final String MEM_ACTIVE = "$ante_saw_invasionActive";

	protected enum Phase {
		PREP,
		TRAVEL,
		GATHER,
		APPROACH,
		STATION,
		BOMBARD,
		SATURATE,
		INVADE,
		NUKE,
		OCCUPY,
		RETURN,
		DONE,
	}

	protected enum DefenderRoll {
		SAME,
		WEAKER,
		PICKET,
	}

	/** One fleet in an invasion force. {@code size} is {@link #SIZE_LARGE}, {@link #SIZE_MEDIUM}, or {@link #SIZE_PICKET}. */
	public static class FleetSpec {
		public String size;
		public float combatFP;

		public FleetSpec(String size, float combatFP) {
			this.size = size;
			this.combatFP = combatFP;
		}

		public static FleetSpec large(float combatFP) {
			return new FleetSpec(SIZE_LARGE, combatFP);
		}

		public static FleetSpec medium(float combatFP) {
			return new FleetSpec(SIZE_MEDIUM, combatFP);
		}

		public static FleetSpec picket(float combatFP) {
			return new FleetSpec(SIZE_PICKET, combatFP);
		}
	}

	/**
	 * One defending fleet. {@code sourceKey} is where it musters. Leave the order's defender list
	 * empty to use the default single rolled fleet at the target.
	 */
	public static class DefenderSpec {
		public String sourceKey;
		public FleetSpec fleet;

		public DefenderSpec(String sourceKey, FleetSpec fleet) {
			this.sourceKey = sourceKey;
			this.fleet = fleet;
		}
	}

	/**
	 * One invasion. {@code captureFactionId} is who receives the market. Leave it null to give the
	 * market to the invading faction. {@code fleets} is the invading force, for example two large
	 * fleets, one medium fleet, and two pickets. {@code defenders} can muster weaker fleets at
	 * several markets; they start moving to the target when the invasion starts.
	 */
	public static class Order {
		public String invaderFactionId;
		public String captureFactionId;
		public String sourceKey;
		public String targetKey;
		public float prepDays = PREP_DAYS;
		public float invadeDays = INVADE_DAYS;
		public FleetSpec[] fleets;
		public DefenderSpec[] defenders;
		public int transports = INVASION_TRANSPORTS;
		/**
		 * A pacification holds the planet, leaves ownership unchanged, and sends the attackers home.
		 * Leave this false for a capture invasion.
		 */
		public boolean pacify;
		/**
		 * After a successful tactical bombardment, destroy the planet with the vanilla Sindria
		 * explosion instead of invading. Leave this false for a capture or a pacification.
		 */
		public boolean nuke;
		/**
		 * After the tactical bombardment, hold a longer saturation bombardment.
		 * Success effects apply only if that saturation finishes. Leave this false
		 * for a capture, a pacification, or a nuke strike.
		 */
		public boolean strategicBombing;
		/** Extra war points for the attacking side when this special mission succeeds. */
		public int successPoints;
		/** War points lost by the attacking side when this special mission fails. */
		public int failPoints;
	}

	protected String sourceId;
	protected String targetId;
	protected String attackerFactionId;
	protected String captureFactionId;
	protected String defenderFactionId;
	protected DefenderRoll defenderRoll;
	protected float prepDays = PREP_DAYS;
	protected float invadeDays = INVADE_DAYS;
	protected int transports = INVASION_TRANSPORTS;
	protected boolean pacify;
	protected boolean nuke;
	protected boolean strategicBombing;
	protected boolean nukeStarted;
	protected int successPoints;
	protected int failPoints;
	protected boolean specialScoreApplied;
	protected FleetSpec[] fleetSpecs;
	protected float attackerCombatFP;
	protected float attackerSpawnFP;
	protected float defenderCombatFP;

	protected List<CampaignFleetAPI> attackers = new ArrayList<CampaignFleetAPI>();
	protected List<CampaignFleetAPI> defenders = new ArrayList<CampaignFleetAPI>();
	protected List<CampaignFleetAPI> gatherCommitted = new ArrayList<CampaignFleetAPI>();
	protected List<CampaignFleetAPI> joinedPlanet = new ArrayList<CampaignFleetAPI>();
	protected SectorEntityToken gatherPoint;
	protected SectorEntityToken inSystemWaypoint;
	protected boolean waypointReached;
	/** Fleets already given the outer-jump order after the hyperspace wait. */
	protected List<CampaignFleetAPI> outerJumpOrdered = new ArrayList<CampaignFleetAPI>();
	protected Phase phase = Phase.PREP;
	protected float pausedStationDays = -1f;
	protected boolean stationHoldLogged;
	protected boolean bombardWaitLogged;
	protected boolean defendersReleased;
	protected boolean gatherTimedOut;
	protected long startTimestamp;
	protected long defenderSpawnTimestamp;
	protected long gatherStartTimestamp;
	protected long gatherReadyTimestamp;
	protected long bombardStartTimestamp;
	protected long saturateStartTimestamp;
	protected long invadeStartTimestamp;
	protected long occupyStartTimestamp;
	protected long bombardPauseTimestamp;
	protected long saturatePauseTimestamp;
	protected long invadePauseTimestamp;
	protected boolean stationFightStarted;
	protected boolean fightWasActive;
	protected long fightReturnTimestamp;
	protected boolean bombardAttempted;
	protected boolean succeeded;
	protected boolean failed;
	protected String outcome;
	protected boolean done;

	public static String spawnDebug() {
		Order order = new Order();
		order.invaderFactionId = DEBUG_FACTION;
		order.captureFactionId = DEBUG_FACTION;
		order.sourceKey = DEBUG_SOURCE;
		order.targetKey = DEBUG_TARGET;
		order.prepDays = PREP_DAYS;
		order.invadeDays = INVADE_DAYS;
		order.transports = INVASION_TRANSPORTS;
		order.fleets = new FleetSpec[] {
				FleetSpec.large(200f),
				FleetSpec.medium(150f),
				FleetSpec.picket(100f),
		};
		return spawn(order);
	}

	/**
	 * Close-to-victory Tri-Tachyon invasion of Ragnar Complex from Culann.
	 * Two large fleets of 200, two medium fleets of 150, and two pickets of 100.
	 * Hegemony defenders muster at Ragnar Complex, Jangala, Raesvelg, and Chicomoztoc, and their
	 * combined strength is below the invading force.
	 */
	public static String spawnRagnar() {
		Order order = new Order();
		order.invaderFactionId = RAGNAR_FACTION;
		order.captureFactionId = RAGNAR_FACTION;
		order.sourceKey = RAGNAR_SOURCE;
		order.targetKey = RAGNAR_TARGET;
		order.prepDays = PREP_DAYS;
		order.invadeDays = INVADE_DAYS;
		order.transports = RAGNAR_TRANSPORTS;
		order.fleets = new FleetSpec[] {
				FleetSpec.large(200f),
				FleetSpec.large(200f),
				FleetSpec.medium(150f),
				FleetSpec.medium(150f),
				FleetSpec.picket(100f),
				FleetSpec.picket(100f),
		};
		order.defenders = new DefenderSpec[] {
				new DefenderSpec("ragnar_complex", FleetSpec.large(160f)),
				new DefenderSpec("jangala", FleetSpec.medium(120f)),
				new DefenderSpec("raesvelg", FleetSpec.picket(70f)),
				new DefenderSpec("chicomoztoc", FleetSpec.picket(50f)),
		};
		order.successPoints = RAGNAR_SUCCESS_POINTS;
		order.failPoints = SPECIAL_FAIL_POINTS;
		return spawn(order);
	}

	/**
	 * Pre-desperation Hegemony pacification of Eochu Bres from Chicomoztoc.
	 * Same force as the Ragnar invasion: two large fleets of 200, two medium fleets of 150,
	 * and two pickets of 100. Tri-Tachyon defenders muster at Eochu Bres and Culann.
	 * Success leaves Eochu Bres with Tri-Tachyon and sends the attackers home.
	 */
	public static String spawnEochu() {
		Order order = new Order();
		order.invaderFactionId = EOCHU_FACTION;
		order.captureFactionId = EOCHU_FACTION;
		order.sourceKey = EOCHU_SOURCE;
		order.targetKey = EOCHU_TARGET;
		order.prepDays = PREP_DAYS;
		order.invadeDays = INVADE_DAYS;
		order.transports = RAGNAR_TRANSPORTS;
		order.pacify = true;
		order.successPoints = EOCHU_SUCCESS_POINTS;
		order.failPoints = SPECIAL_FAIL_POINTS;
		order.fleets = new FleetSpec[] {
				FleetSpec.large(200f),
				FleetSpec.large(200f),
				FleetSpec.medium(150f),
				FleetSpec.medium(150f),
				FleetSpec.picket(100f),
				FleetSpec.picket(100f),
		};
		order.defenders = new DefenderSpec[] {
				new DefenderSpec("eochu_bres", FleetSpec.large(160f)),
				new DefenderSpec("culann", FleetSpec.medium(120f)),
		};
		return spawn(order);
	}

	/**
	 * Tri-Tachyon strike on the Hegemony capital. Meant for a later high-devastation,
	 * Tri-Tachyon-winning trigger, which is not wired yet.
	 * Five large fleets of 220, three medium fleets of 160, and two pickets of 110.
	 * 1800 combat FP, plus 12 Valkyries.
	 * Hegemony defenders muster at Chicomoztoc, Coatl, Jangala, and Eventide.
	 * After a successful tactical bombardment the force destroys Chicomoztoc instead of invading.
	 */
	public static String spawnAztlan() {
		Order order = new Order();
		order.invaderFactionId = AZTLAN_FACTION;
		order.captureFactionId = AZTLAN_FACTION;
		order.sourceKey = AZTLAN_SOURCE;
		order.targetKey = AZTLAN_TARGET;
		order.prepDays = PREP_DAYS;
		order.invadeDays = INVADE_DAYS;
		order.transports = RAGNAR_TRANSPORTS;
		order.nuke = true;
		order.successPoints = AZTLAN_SUCCESS_POINTS;
		order.failPoints = SPECIAL_FAIL_POINTS;
		order.fleets = new FleetSpec[] {
				FleetSpec.large(220f),
				FleetSpec.large(220f),
				FleetSpec.large(220f),
				FleetSpec.large(220f),
				FleetSpec.large(220f),
				FleetSpec.medium(160f),
				FleetSpec.medium(160f),
				FleetSpec.medium(160f),
				FleetSpec.picket(110f),
				FleetSpec.picket(110f),
		};
		order.defenders = new DefenderSpec[] {
				new DefenderSpec("chicomoztoc", FleetSpec.large(180f)),
				new DefenderSpec("coatl", FleetSpec.medium(140f)),
				new DefenderSpec("jangala", FleetSpec.medium(120f)),
				new DefenderSpec("eventide", FleetSpec.picket(80f)),
		};
		return spawn(order);
	}

	/**
	 * Hegemony strike on the Tri-Tachyon military world. Debug only.
	 * Same sequence and force as the Aztlan strike: five large fleets of 220,
	 * three medium fleets of 160, and two pickets of 110, mustering at Chicomoztoc.
	 * 1800 combat FP, plus 12 Valkyries.
	 * Tri-Tachyon defenders muster at Culann, Eochu Bres, Tibicena, and Skathi.
	 * After a successful tactical bombardment the force destroys Culann instead of invading.
	 * Not scheduled from devastation or balance.
	 */
	public static String spawnCulann() {
		Order order = new Order();
		order.invaderFactionId = CULANN_FACTION;
		order.captureFactionId = CULANN_FACTION;
		order.sourceKey = CULANN_SOURCE;
		order.targetKey = CULANN_TARGET;
		order.prepDays = PREP_DAYS;
		order.invadeDays = INVADE_DAYS;
		order.transports = RAGNAR_TRANSPORTS;
		order.nuke = true;
		order.successPoints = CULANN_SUCCESS_POINTS;
		order.failPoints = SPECIAL_FAIL_POINTS;
		order.fleets = new FleetSpec[] {
				FleetSpec.large(220f),
				FleetSpec.large(220f),
				FleetSpec.large(220f),
				FleetSpec.large(220f),
				FleetSpec.large(220f),
				FleetSpec.medium(160f),
				FleetSpec.medium(160f),
				FleetSpec.medium(160f),
				FleetSpec.picket(110f),
				FleetSpec.picket(110f),
		};
		order.defenders = new DefenderSpec[] {
				new DefenderSpec("culann", FleetSpec.large(180f)),
				new DefenderSpec("eochu_bres", FleetSpec.medium(140f)),
				new DefenderSpec("tibicena", FleetSpec.medium(120f)),
				new DefenderSpec("skathi", FleetSpec.picket(80f)),
		};
		return spawn(order);
	}

	/**
	 * Desperate Tri-Tachyon strategic bombing of Nachiketa from Culann.
	 * Same force as the Ragnar invasion: two large fleets of 200, two medium fleets of 150,
	 * and two pickets of 100, plus 12 Valkyries. Hegemony defenders muster at Nachiketa,
	 * Yama, Jangala, and Chicomoztoc.
	 */
	public static String spawnNachiketaBombing() {
		Order order = bombingOrder(NACHIKETA_BOMB_FACTION, NACHIKETA_BOMB_SOURCE, NACHIKETA_BOMB_TARGET);
		order.defenders = new DefenderSpec[] {
				new DefenderSpec("nachiketa", FleetSpec.large(160f)),
				new DefenderSpec("yama", FleetSpec.medium(120f)),
				new DefenderSpec("jangala", FleetSpec.picket(70f)),
				new DefenderSpec("chicomoztoc", FleetSpec.picket(50f)),
		};
		return spawn(order);
	}

	/**
	 * Desperate Hegemony strategic bombing of Eochu Bres from Chicomoztoc.
	 * Same force as the Nachiketa bombing. Tri-Tachyon defenders muster at Eochu Bres and Culann.
	 * This is not the Hegemony pacification spawned by {@link #spawnEochu()}.
	 */
	public static String spawnEochuBombing() {
		Order order = bombingOrder(EOCHU_BOMB_FACTION, EOCHU_BOMB_SOURCE, EOCHU_BOMB_TARGET);
		order.defenders = new DefenderSpec[] {
				new DefenderSpec("eochu_bres", FleetSpec.large(160f)),
				new DefenderSpec("culann", FleetSpec.medium(120f)),
		};
		return spawn(order);
	}

	protected static Order bombingOrder(String factionId, String sourceKey, String targetKey) {
		Order order = new Order();
		order.invaderFactionId = factionId;
		order.captureFactionId = factionId;
		order.sourceKey = sourceKey;
		order.targetKey = targetKey;
		order.prepDays = PREP_DAYS;
		order.invadeDays = INVADE_DAYS;
		order.transports = RAGNAR_TRANSPORTS;
		order.strategicBombing = true;
		order.successPoints = STRATEGIC_BOMBING_SUCCESS_POINTS;
		order.failPoints = SPECIAL_FAIL_POINTS;
		order.fleets = new FleetSpec[] {
				FleetSpec.large(200f),
				FleetSpec.large(200f),
				FleetSpec.medium(150f),
				FleetSpec.medium(150f),
				FleetSpec.picket(100f),
				FleetSpec.picket(100f),
		};
		return order;
	}

	/**
	 * Slight-win Tri-Tachyon invasion of Raesvelg from Culann.
	 * Same force as the Ragnar invasion: two large fleets of 200, two medium fleets of 150,
	 * and two pickets of 100, plus 12 Valkyries. Hegemony defenders muster at Raesvelg,
	 * Ragnar Complex, Jangala, and Chicomoztoc. Success takes Raesvelg for Tri-Tachyon.
	 */
	public static String spawnRaesvelg() {
		Order order = slightWinOrder(RAESVELG_FACTION, RAESVELG_SOURCE, RAESVELG_TARGET);
		order.defenders = new DefenderSpec[] {
				new DefenderSpec("raesvelg", FleetSpec.large(160f)),
				new DefenderSpec("ragnar_complex", FleetSpec.medium(120f)),
				new DefenderSpec("jangala", FleetSpec.picket(70f)),
				new DefenderSpec("chicomoztoc", FleetSpec.picket(50f)),
		};
		return spawn(order);
	}

	/**
	 * Slight-win Hegemony invasion of Skathi from Chicomoztoc.
	 * Same force as the Raesvelg invasion. Tri-Tachyon defenders muster at Skathi,
	 * Culann, and Eochu Bres. Success takes Skathi for the Hegemony.
	 */
	public static String spawnSkathi() {
		Order order = slightWinOrder(SKATHI_FACTION, SKATHI_SOURCE, SKATHI_TARGET);
		order.defenders = new DefenderSpec[] {
				new DefenderSpec("skathi", FleetSpec.large(160f)),
				new DefenderSpec("culann", FleetSpec.medium(120f)),
				new DefenderSpec("eochu_bres", FleetSpec.picket(70f)),
		};
		return spawn(order);
	}

	protected static Order slightWinOrder(String factionId, String sourceKey, String targetKey) {
		Order order = new Order();
		order.invaderFactionId = factionId;
		order.captureFactionId = factionId;
		order.sourceKey = sourceKey;
		order.targetKey = targetKey;
		order.prepDays = PREP_DAYS;
		order.invadeDays = INVADE_DAYS;
		order.transports = RAGNAR_TRANSPORTS;
		order.fleets = new FleetSpec[] {
				FleetSpec.large(200f),
				FleetSpec.large(200f),
				FleetSpec.medium(150f),
				FleetSpec.medium(150f),
				FleetSpec.picket(100f),
				FleetSpec.picket(100f),
		};
		return order;
	}

	/**
	 * Starts one invasion. There is no cooldown. A target that already has an invasion is refused.
	 */
	public static String spawn(Order order) {
		if (order == null) return spawnFailure(null, null, "Invasion order is missing.");
		String factionId = order.invaderFactionId;
		String targetKey = order.targetKey;
		boolean bombing = order.strategicBombing;
		if (!SecondAIWar.isActive()) {
			return spawnFailure(targetKey, factionId, "The Second AI War event is not running. Use AnteWarStart first.", bombing);
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			return spawnFailure(targetKey, factionId, SAWCeasefire.BLOCK_MESSAGE, bombing);
		}
		if (factionId == null || Global.getSector().getFaction(factionId) == null) {
			return spawnFailure(targetKey, factionId, "Invading faction is missing.", bombing);
		}
		String captureId = order.captureFactionId != null ? order.captureFactionId : factionId;
		if (Global.getSector().getFaction(captureId) == null) {
			return spawnFailure(targetKey, factionId, "Capture faction is missing.", bombing);
		}
		if (order.fleets == null || order.fleets.length == 0) {
			return spawnFailure(targetKey, factionId, bombing ? "Strategic bombing force is missing." : "Invasion force is missing.", bombing);
		}
		for (int i = 0; i < order.fleets.length; i++) {
			FleetSpec spec = order.fleets[i];
			if (spec == null || spec.combatFP <= 0f || !knownSize(spec.size)) {
				return spawnFailure(targetKey, factionId, (bombing ? "Strategic bombing fleet " : "Invasion fleet ") + (i + 1) + " has no valid size.", bombing);
			}
		}
		if (order.prepDays <= 0f || order.invadeDays <= 0f) {
			return spawnFailure(targetKey, factionId, "Preparation and invasion lengths must be longer than zero.", bombing);
		}
		if (order.defenders != null) {
			for (int i = 0; i < order.defenders.length; i++) {
				DefenderSpec spec = order.defenders[i];
				if (spec == null || spec.fleet == null || spec.fleet.combatFP <= 0f || !knownSize(spec.fleet.size)) {
					return spawnFailure(targetKey, factionId, "Defending fleet " + (i + 1) + " has no valid size.", bombing);
				}
			}
		}
		MarketAPI source = findMarket(order.sourceKey);
		MarketAPI target = findMarket(targetKey);
		if (source == null || source.getPrimaryEntity() == null) {
			return spawnFailure(targetKey, factionId, "Source market " + order.sourceKey + " is missing.", bombing);
		}
		if (target == null || target.getPrimaryEntity() == null) {
			return spawnFailure(targetKey, factionId, "Target market " + targetKey + " is missing.", bombing);
		}
		if (!factionId.equals(source.getFactionId())) {
			return spawnFailure(target.getId(), factionId,
					source.getName() + " is not owned by " + factionDisplayName(factionId) + ".", bombing);
		}
		if (order.strategicBombing) {
			if (factionId.equals(target.getFactionId())) {
				return spawnFailure(target.getId(), factionId, target.getName() + " is already owned by " + factionDisplayName(factionId) + ".", true);
			}
			if (target.isPlanetConditionMarketOnly()) {
				return spawnFailure(target.getId(), factionId, target.getName() + " is already decivilized.", true);
			}
		} else if (order.nuke) {
			if (factionId.equals(target.getFactionId())) {
				return spawnFailure(target.getId(), factionId, target.getName() + " is already owned by " + factionDisplayName(factionId) + ".");
			}
			if (target.isPlanetConditionMarketOnly() || SAWAztlanNukeEffects.alreadyDestroyed(target.getId())) {
				return spawnFailure(target.getId(), factionId, target.getName() + " is already destroyed.");
			}
		} else if (order.pacify) {
			if (factionId.equals(target.getFactionId())) {
				return spawnFailure(target.getId(), factionId, target.getName() + " is already owned by " + factionDisplayName(factionId) + ".");
			}
		} else if (captureId.equals(target.getFactionId())) {
			return spawnFailure(target.getId(), factionId, target.getName() + " is already owned by the capture faction.");
		}
		if (isTargetActive(target.getId())) {
			return spawnFailure(target.getId(), factionId,
					bombing ? "A mission is already active for that target." : "An invasion is already active for that target.",
					bombing);
		}

		SAWInvasionMission mission = new SAWInvasionMission();
		String error = mission.begin(order, captureId, source, target);
		if (error != null) return spawnFailure(target.getId(), factionId, error, bombing);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	protected static boolean knownSize(String size) {
		return SIZE_LARGE.equals(size) || SIZE_MEDIUM.equals(size) || SIZE_PICKET.equals(size);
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
		return "Debug invasions. tibicena: three pirate fleets from Kanta's Den [kantas_den] to Tibicena [tibicena], "
				+ "a large fleet of 200, a medium fleet of 150, and a picket of 100 combat fleet points. "
				+ "ragnar: a Tri-Tachyon invasion from Culann [culann] to Ragnar Complex [ragnar_complex], "
				+ "two large fleets of 200, two medium fleets of 150, and two pickets of 100. "
				+ "Hegemony defenders muster at Ragnar Complex, Jangala, Raesvelg, and Chicomoztoc and move to Ragnar Complex. "
				+ "The force fights the station if one is present, then bombards only after the fight is won and the fleets are orbiting the planet, then invades for "
				+ (int) INVADE_DAYS + " days. A destroyed station does not finish repairs while the invasion holds the planet. "
				+ "An uninterrupted invasion takes the planet, and the fleets stay there for "
				+ (int) OCCUPY_DAYS + " days before despawning. "
				+ "eochu: a Hegemony pacification from Chicomoztoc [chicomoztoc] to Eochu Bres [eochu_bres], "
				+ "the same force sizes as the Ragnar invasion. Tri-Tachyon defenders muster at Eochu Bres and Culann and move to Eochu Bres. "
				+ "The force fights the station if one is present, then bombards only after the fight is won and the fleets are orbiting the planet, then pacifies for "
				+ (int) INVADE_DAYS + " days. Success leaves Eochu Bres with Tri-Tachyon and sends the attackers home. "
				+ "chicomoztoc: a Tri-Tachyon strike from Culann [culann] to Chicomoztoc [chicomoztoc], "
				+ "five large fleets of 220, three medium fleets of 160, and two pickets of 110. "
				+ "Hegemony defenders muster at Chicomoztoc, Coatl, Jangala, and Eventide and move to Chicomoztoc. "
				+ "The force fights the station if one is present, then bombards only after the fight is won and the fleets are orbiting the planet, then destroys Chicomoztoc with the vanilla Sindria explosion instead of invading. "
				+ "culann: a Hegemony strike from Chicomoztoc [chicomoztoc] to Culann [culann], "
				+ "the same force sizes as the Chicomoztoc strike. Tri-Tachyon defenders muster at Culann, Eochu Bres, Tibicena, and Skathi and move to Culann. "
				+ "The force fights the station if one is present, then bombards only after the fight is won and the fleets are orbiting the planet, then destroys Culann with the vanilla Sindria explosion instead of invading. "
				+ "raesvelg: a Tri-Tachyon slight-win invasion from Culann [culann] to Raesvelg [raesvelg], "
				+ "the same force sizes as the Ragnar invasion, plus 12 Valkyries. Hegemony defenders muster at Raesvelg, Ragnar Complex, Jangala, and Chicomoztoc and move to Raesvelg. "
				+ "The force fights the station if one is present, then bombards only after the fight is won and the fleets are orbiting the planet, then invades for "
				+ (int) INVADE_DAYS + " days. An uninterrupted invasion takes Raesvelg for Tri-Tachyon. "
				+ "skathi: a Hegemony slight-win invasion from Chicomoztoc [chicomoztoc] to Skathi [skathi], "
				+ "the same force sizes. Tri-Tachyon defenders muster at Skathi, Culann, and Eochu Bres and move to Skathi. "
				+ "The force fights the station if one is present, then bombards only after the fight is won and the fleets are orbiting the planet, then invades for "
				+ (int) INVADE_DAYS + " days. An uninterrupted invasion takes Skathi for the Hegemony. "
				+ "Every invasion gathers in hyperspace near the target, then goes to the jump it waited at and enters through that jump, then regroups at the matching jump inside. "
				+ "There is no spawn cooldown. Strategic bombing is a separate command: AnteWarBombard nachiketa or AnteWarBombard eochu.";
	}

	public static String describeBombingOptions() {
		return "Strategic bombing. nachiketa: Tri-Tachyon strategic bombing from Culann [culann] to Nachiketa [nachiketa], "
				+ "two large fleets of 200, two medium fleets of 150, and two pickets of 100, plus 12 Valkyries. "
				+ "Hegemony defenders muster at Nachiketa, Yama, Jangala, and Chicomoztoc. "
				+ "Success decivilizes Nachiketa and leaves its battlestation on the map as an abandoned station. "
				+ "eochu: Hegemony strategic bombing from Chicomoztoc [chicomoztoc] to Eochu Bres [eochu_bres], "
				+ "the same force sizes. Tri-Tachyon defenders muster at Eochu Bres and Culann. "
				+ "The force fights the station if one is present, then bombards only after the fight is won and the fleets are orbiting the planet, performs a tactical bombardment, then saturates the planet for "
				+ (int) SATURATION_DAYS + " days. Success effects apply only if that saturation finishes. "
				+ "Successful Eochu Bres bombing removes the orbital solar array. The physical mirrors are then bombarded for 3 days, close toward the planet, and are removed; once they are gone, Eochu Bres gains the vanilla Cold condition. "
				+ "This is not the Hegemony pacification of Eochu Bres. That mission stays on AnteWarInvade eochu. "
				+ "The war must be running.";
	}

	protected String begin(Order order, String captureId, MarketAPI source, MarketAPI target) {
		sourceId = source.getId();
		targetId = target.getId();
		attackerFactionId = order.invaderFactionId;
		captureFactionId = captureId;
		defenderFactionId = target.getFactionId();
		prepDays = order.prepDays;
		invadeDays = order.invadeDays;
		transports = Math.max(0, order.transports);
		pacify = order.pacify;
		nuke = order.nuke;
		strategicBombing = order.strategicBombing;
		nukeStarted = false;
		successPoints = Math.max(0, order.successPoints);
		failPoints = Math.max(0, order.failPoints);
		specialScoreApplied = false;
		fleetSpecs = order.fleets;

		attackerCombatFP = 0f;
		for (int i = 0; i < fleetSpecs.length; i++) {
			attackerCombatFP += fleetSpecs[i].combatFP;
		}

		for (int i = 0; i < fleetSpecs.length; i++) {
			FleetSpec spec = fleetSpecs[i];
			CampaignFleetAPI fleet = createWarFleet(source, attackerFactionId, spec.combatFP,
					fleetType(spec.size), maxShipSize(spec.size));
			if (fleet == null) {
				despawnAttackers();
				return "Failed to create " + (strategicBombing ? "strategic bombing" : "invasion")
						+ " fleet " + (i + 1) + " at " + source.getName() + ".";
			}
			attackers.add(fleet);
		}
		addTransports();

		String defenderError = spawnDefenders(order, target);
		if (defenderError != null) {
			despawnAttackers();
			despawnDefenders();
			return defenderError;
		}

		for (int i = 0; i < attackers.size(); i++) {
			placeAt(attackers.get(i), source.getPrimaryEntity(), 80f + i * 40f);
			configureAttacker(attackers.get(i), target, i);
			attackers.get(i).forceSync();
		}
		attackerSpawnFP = Math.max(1f, remainingFP());

		startTimestamp = Global.getSector().getClock().getTimestamp();
		defenderSpawnTimestamp = startTimestamp;
		phase = Phase.PREP;
		givePrepAssignments(source);

		Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		AntebellumModPlugin.log.info("Antebellum: " + logKind() + " spawned " + source.getName() + " -> "
				+ target.getName() + " faction=" + attackerFactionId
				+ " capture=" + captureFactionId
				+ " fleets=" + attackers.size()
				+ " attackerCombatFP=" + (int) attackerCombatFP
				+ " attackerFP=" + (int) attackerSpawnFP
				+ " prepDays=" + (int) prepDays
				+ " invadeDays=" + (int) invadeDays
				+ " defenderRoll=" + defenderRoll + " defenderCombatFP=" + (int) defenderCombatFP);
		postMessage(describeSpawn(), false);
		return null;
	}

	protected String describeSpawn() {
		MarketAPI source = market(sourceId);
		MarketAPI target = market(targetId);
		String sourceName = source != null ? source.getName() : sourceId;
		String targetName = target != null ? target.getName() : targetId;
		String kind = strategicBombing ? " strategic bombing: " : nuke ? " strike: " : pacify ? " pacification: " : " invasion: ";
		String hold = strategicBombing
				? "then saturate the planet for " + (int) SATURATION_DAYS
						+ " days. Success effects apply only if that saturation finishes. The force returns home."
				: nuke
				? "then destroy the planet with the vanilla Sindria explosion. The force returns home."
				: pacify
				? "then pacify for " + (int) invadeDays + " days. An uninterrupted pacification leaves "
						+ targetName + " with its current owner, and the force returns home."
				: "then invade for " + (int) invadeDays + " days. An uninterrupted invasion takes the planet, "
						+ "and the force stays there for " + (int) OCCUPY_DAYS + " days before despawning.";
		return attackerFactionName() + kind + sourceName + " -> " + targetName
				+ ". " + (strategicBombing ? "Strategic bombing force " : "Invasion force ")
				+ attackers.size() + (attackers.size() == 1 ? " fleet, " : " fleets, ")
				+ (int) attackerSpawnFP + " FP after transports ("
				+ (int) attackerCombatFP + " combat FP + " + transports + " Valkyries). "
				+ describeForce() + (pacify || nuke || strategicBombing ? "" : " Capture faction " + factionDisplayName(captureFactionId) + ". ")
				+ describeDefenders() + ". "
				+ "Prep " + (int) prepDays + " days, then gather in hyperspace near the target for up to "
				+ (int) GATHER_TIME_LIMIT_DAYS + " days, then go to the jump they waited at and enter through it, "
				+ "then regroup at the matching jump inside the system, then station fight if a station is present, then bombard, "
				+ hold;
	}

	protected String spawnDefenders(Order order, MarketAPI target) {
		defenders.clear();
		defenderCombatFP = 0f;
		if (order.defenders == null || order.defenders.length == 0) {
			defenderRoll = rollDefender();
			if (defenderRoll == DefenderRoll.SAME) defenderCombatFP = BIGGEST_COMBAT_FP;
			else if (defenderRoll == DefenderRoll.WEAKER) defenderCombatFP = WEAKER_COMBAT_FP;
			else defenderCombatFP = PICKET_COMBAT_FP;

			String defenderType = defenderRoll == DefenderRoll.PICKET ? FleetTypes.PATROL_SMALL : FleetTypes.PATROL_LARGE;
			int maxShipSize = defenderRoll == DefenderRoll.PICKET ? 2 : -1;
			CampaignFleetAPI fleet = createWarFleet(target, defenderFactionId, defenderCombatFP, defenderType, maxShipSize);
			if (fleet == null) return "Failed to create the defending fleet at " + target.getName() + ".";
			defenders.add(fleet);
			placeAt(fleet, target.getPrimaryEntity(), 120f);
			configureDefender(fleet, target, target, defenderRoll == DefenderRoll.PICKET);
			giveDefenderOrbit(fleet, target);
			return null;
		}

		defenderRoll = null;
		for (int i = 0; i < order.defenders.length; i++) {
			DefenderSpec spec = order.defenders[i];
			MarketAPI muster = findMarket(spec.sourceKey);
			if (muster == null || muster.getPrimaryEntity() == null) {
				return "Defender source " + spec.sourceKey + " is missing.";
			}
			if (!defenderFactionId.equals(muster.getFactionId())) {
				return muster.getName() + " is not owned by " + factionDisplayName(defenderFactionId) + ".";
			}
			CampaignFleetAPI fleet = createWarFleet(muster, defenderFactionId, spec.fleet.combatFP,
					fleetType(spec.fleet.size), maxShipSize(spec.fleet.size));
			if (fleet == null) {
				return "Failed to create the defending fleet at " + muster.getName() + ".";
			}
			defenders.add(fleet);
			defenderCombatFP += spec.fleet.combatFP;
			placeAt(fleet, muster.getPrimaryEntity(), 120f + i * 40f);
			configureDefender(fleet, target, muster, spec.fleet != null && SIZE_PICKET.equals(spec.fleet.size));
			if (target.getId().equals(muster.getId())) giveDefenderOrbit(fleet, target);
			else giveDefenderTravel(fleet, target);
		}
		if (defenders.isEmpty()) return "Failed to create the defending fleets at " + target.getName() + ".";
		return null;
	}

	protected String describeDefenders() {
		if (defenderRoll != null) {
			return "Defender " + defenderRoll.name().toLowerCase() + " (" + (int) defenderCombatFP + " combat FP)";
		}
		return "Defenders " + defenders.size() + (defenders.size() == 1 ? " fleet" : " fleets")
				+ " (" + (int) defenderCombatFP + " combat FP), moving to the target";
	}

	protected String describeForce() {
		if (fleetSpecs == null || fleetSpecs.length == 0) return "";
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < fleetSpecs.length; i++) {
			if (i > 0) sb.append(", ");
			sb.append(fleetSpecs[i].size).append(" ").append((int) fleetSpecs[i].combatFP);
		}
		sb.append(". ");
		return sb.toString();
	}

	protected DefenderRoll rollDefender() {
		float r = new Random().nextFloat();
		if (r < 0.20f) return DefenderRoll.SAME;
		if (r < 0.60f) return DefenderRoll.WEAKER;
		return DefenderRoll.PICKET;
	}

	protected String fleetType(String size) {
		if (SIZE_PICKET.equals(size)) return FleetTypes.PATROL_SMALL;
		if (SIZE_MEDIUM.equals(size)) return FleetTypes.PATROL_MEDIUM;
		return FleetTypes.TASK_FORCE;
	}

	protected int maxShipSize(String size) {
		if (SIZE_PICKET.equals(size)) return 2;
		if (SIZE_MEDIUM.equals(size)) return 3;
		return -1;
	}

	protected String fleetName(String size) {
		if (strategicBombing) {
			if (SIZE_MEDIUM.equals(size)) return "Strategic Bombing Detachment";
			if (SIZE_PICKET.equals(size)) return "Strategic Bombing Scout";
			return "Strategic Bombing Fleet";
		}
		if (SIZE_MEDIUM.equals(size)) return "Invasion Detachment";
		if (SIZE_PICKET.equals(size)) return "Invasion Scout";
		return "Invasion Fleet";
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

	protected void addTransports() {
		if (attackers.isEmpty() || transports <= 0) return;
		int each = transports / attackers.size();
		int extra = transports % attackers.size();
		for (int i = 0; i < attackers.size(); i++) {
			int count = each + (i < extra ? 1 : 0);
			addTransports(attackers.get(i), count);
		}
	}

	protected void addTransports(CampaignFleetAPI fleet, int count) {
		if (fleet == null || count <= 0) return;
		for (int i = 0; i < count; i++) {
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

	protected void configureAttacker(CampaignFleetAPI fleet, MarketAPI target, int index) {
		String size = fleetSpecs != null && index < fleetSpecs.length ? fleetSpecs[index].size : SIZE_LARGE;
		fleet.setName(fleetName(size));
		fleet.getMemoryWithoutUpdate().set(MEM_ATTACKER, true);
		makeHostileTo(fleet, target.getFactionId());
		holdMissionCourse(fleet);
	}

	protected void configureDefender(CampaignFleetAPI fleet, MarketAPI target, MarketAPI muster, boolean picket) {
		String home = muster != null ? muster.getName() : target.getName();
		fleet.setName(home + (picket ? " Defense Picket" : " Defense Fleet"));
		fleet.getMemoryWithoutUpdate().set(MEM_DEFENDER, true);
		if (muster != null && muster.getId() != null) {
			fleet.getMemoryWithoutUpdate().set(MEM_DEFENDER_MUSTER, muster.getId());
		} else if (target != null && target.getId() != null) {
			fleet.getMemoryWithoutUpdate().set(MEM_DEFENDER_MUSTER, target.getId());
		}
		makeHostileTo(fleet, attackerFactionId);
		holdMissionCourse(fleet);
	}

	protected void giveDefenderTravel(CampaignFleetAPI fleet, MarketAPI target) {
		if (fleet == null || target == null || target.getPrimaryEntity() == null) return;
		fleet.clearAssignments();
		fleet.addAssignment(FleetAssignment.GO_TO_LOCATION, target.getPrimaryEntity(), 1000f,
				"moving to defend " + target.getName());
		clearPlanetOrbit(fleet);
	}

	protected void holdMissionCourse(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_FLEET_DO_NOT_GET_SIDETRACKED, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_BUSY, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_SPECIAL_ACTION, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_NO_MILITARY_RESPONSE, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_NOT_CHASING_GHOST, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.DO_NOT_TRY_TO_AVOID_NEARBY_FLEETS, true);
	}

	/**
	 * Keep the fleet on the invasion while it travels or waits. Ignoring other fleets during
	 * that stretch stops the campaign AI from peeling off into an unrelated fight.
	 */
	protected void keepInvasionAssignment(CampaignFleetAPI fleet, boolean traveling) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().set(MEM_ATTACKER, true);
		holdMissionCourse(fleet);
		if (traveling) {
			fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_IGNORES_OTHER_FLEETS, true);
			clearUnrelatedPursuit(fleet);
		} else {
			fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_IGNORES_OTHER_FLEETS);
		}
	}

	protected void keepForceAssigned(boolean traveling) {
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (fleetAlive(fleet)) keepInvasionAssignment(fleet, traveling);
		}
	}

	protected boolean travelingOrGathering() {
		return phase == Phase.TRAVEL || phase == Phase.GATHER || phase == Phase.APPROACH;
	}

	protected void clearUnrelatedPursuit(CampaignFleetAPI fleet) {
		if (!fleetAlive(fleet) || fleet.getBattle() != null || fleet.getAI() == null) return;
		if (!(fleet.getAI() instanceof ModularFleetAIAPI)) return;
		TacticalModulePlugin tactical = ((ModularFleetAIAPI) fleet.getAI()).getTacticalModule();
		if (tactical == null || tactical.getTarget() == null) return;
		tactical.setTarget(null);
		tactical.forceTargetReEval();
	}

	protected void ignoreInterdictionRetreat() {
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.getAI() == null) continue;
			if (!(fleet.getAI() instanceof ModularFleetAIAPI)) continue;
			NavigationModulePlugin nav = ((ModularFleetAIAPI) fleet.getAI()).getNavModule();
			if (nav != null) nav.clearAvoidList();
		}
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
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (fleetAlive(fleet) && target != null) makeHostileTo(fleet, target.getFactionId());
		}
		if (!defendersReleased && attackerFactionId != null) {
			for (int i = 0; i < defenders.size(); i++) {
				CampaignFleetAPI fleet = defenders.get(i);
				if (fleetAlive(fleet)) makeHostileTo(fleet, attackerFactionId);
			}
		}
	}

	protected CampaignFleetAPI lead() {
		if (gatherTimedOut && !gatherCommitted.isEmpty()) {
			for (int i = 0; i < gatherCommitted.size(); i++) {
				CampaignFleetAPI fleet = gatherCommitted.get(i);
				if (fleetAlive(fleet) && !fleet.isEmpty()) return fleet;
			}
		}
		for (int i = 0; i < attackers.size(); i++) {
			if (fleetAlive(attackers.get(i)) && !attackers.get(i).isEmpty()) return attackers.get(i);
		}
		return null;
	}

	protected boolean forceAlive() {
		return lead() != null;
	}

	protected float remainingFP() {
		float fp = 0f;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (fleetAlive(fleet) && !fleet.isEmpty()) fp += fleet.getFleetPoints();
		}
		return fp;
	}

	protected boolean forceInBattle() {
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (fleetAlive(fleet) && fleet.getBattle() != null) return true;
		}
		return false;
	}

	protected void givePrepAssignments(MarketAPI source) {
		if (source == null || source.getPrimaryEntity() == null) return;
		float left = prepDays - Global.getSector().getClock().getElapsedDaysSince(startTimestamp);
		if (left < 0.2f) left = 0.2f;
		orderLead(FleetAssignment.ORBIT_PASSIVE, source.getPrimaryEntity(), left,
				"preparing to " + travelVerb() + " " + nameOf(targetId));
		orderEscorts();
	}

	protected SectorEntityToken travelDestination(MarketAPI target) {
		if (target == null) return null;
		SectorEntityToken destination = target.getPrimaryEntity();
		CampaignFleetAPI lead = lead();
		if (stationCanFight(target)) {
			CampaignFleetAPI station = Misc.getStationFleet(target);
			if (station != null) destination = station;
			else if (lead != null) {
				SectorEntityToken stationEntity = Misc.getStationEntity(target, lead);
				if (stationEntity != null) destination = stationEntity;
			}
		}
		return destination;
	}

	protected void giveTravelAssignments(MarketAPI target) {
		giveApproachAssignments(target);
	}

	protected void beginTravel(MarketAPI target) {
		if (ensureGatherPoint(target) == null) {
			AntebellumModPlugin.log.info("Antebellum: invasion found no hyperspace gather point near "
					+ (target != null ? target.getName() : targetId) + "; traveling straight to the target.");
			beginApproach(target, false);
			return;
		}
		phase = Phase.TRAVEL;
		giveGatherTravel(target);
		AntebellumModPlugin.log.info("Antebellum: invasion traveling to gather at " + gatherName()
				+ " near " + (target != null ? target.getName() : targetId) + ".");
	}

	protected void giveGatherTravel(MarketAPI target) {
		SectorEntityToken gather = ensureGatherPoint(target);
		if (gather == null) {
			beginApproach(target, false);
			return;
		}
		ignoreInterdictionRetreat();
		String text = "traveling to gather for the " + forceNoun() + " of "
				+ (target != null ? target.getName() : targetId);
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			keepInvasionAssignment(fleet, true);
			if (fleetAtGather(fleet, gather)) {
				orderFleet(fleet, FleetAssignment.ORBIT_PASSIVE, gather, GATHER_TIME_LIMIT_DAYS + 1f,
						"waiting to gather for the " + forceNoun());
			} else {
				orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, gather, 1000f, text);
			}
		}
	}

	protected void giveGatherWait(MarketAPI target) {
		giveGatherTravel(target);
	}

	protected void giveApproachAssignments(MarketAPI target) {
		if (target == null) return;
		if (!waypointReached && inSystemWaypoint != null) {
			giveWaypointAssignments(target);
			return;
		}
		SectorEntityToken destination = travelDestination(target);
		if (destination == null) return;
		ignoreInterdictionRetreat();
		String text = "traveling to " + travelVerb() + " " + target.getName();
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			keepInvasionAssignment(fleet, true);
			orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, destination, 1000f, text);
		}
		orderCatchUp(target);
	}

	protected void giveWaypointAssignments(MarketAPI target) {
		if (target == null || inSystemWaypoint == null) return;
		ignoreInterdictionRetreat();
		String wait = "regrouping at " + SAWHyperspaceGather.name(inSystemWaypoint)
				+ " for the " + forceNoun() + " of " + target.getName();
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (gatherTimedOut && catchingUp(fleet)) continue;
			keepInvasionAssignment(fleet, true);
			orderApproachHop(fleet, target, wait);
		}
		orderCatchUp(target);
	}

	protected void orderApproachHop(CampaignFleetAPI fleet, MarketAPI target, String waitText) {
		SectorEntityToken hop = approachHop(fleet, target);
		if (hop == null) return;
		SectorEntityToken place = target != null ? target.getPrimaryEntity() : null;
		SectorEntityToken entrance = SAWHyperspaceGather.pickHyperEntrance(gatherPoint, place);
		if (entrance != null && hop == entrance) {
			if (!outerJumpOrdered.contains(fleet)) outerJumpOrdered.add(fleet);
			orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, entrance, 1000f,
					"going to " + SAWHyperspaceGather.name(entrance) + " to enter " + target.getName());
			return;
		}
		if (hop == inSystemWaypoint && fleetAtWaypoint(fleet)) {
			orderFleet(fleet, FleetAssignment.ORBIT_PASSIVE, inSystemWaypoint, 2f, waitText);
			return;
		}
		orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, hop, 1000f,
				"entering " + target.getName() + " by " + SAWHyperspaceGather.name(hop));
	}

	protected SectorEntityToken approachHop(CampaignFleetAPI fleet, MarketAPI target) {
		if (inSystemWaypoint == null) return travelDestination(target);
		if (waypointReached && fleetInTargetSystem(fleet, target)) return travelDestination(target);
		SectorEntityToken place = target != null ? target.getPrimaryEntity() : null;
		return SAWHyperspaceGather.entryHop(fleet, gatherPoint, inSystemWaypoint, place,
				outerJumpOrdered.contains(fleet));
	}

	protected boolean fleetInTargetSystem(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || target == null || target.getPrimaryEntity() == null) return false;
		return fleet.getContainingLocation() == target.getPrimaryEntity().getContainingLocation();
	}

	protected void orderCatchUp(MarketAPI target) {
		if (!gatherTimedOut || target == null) return;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!catchingUp(fleet) || fleet.getBattle() != null) continue;
			keepInvasionAssignment(fleet, true);
			if (inSystemWaypoint != null && (!waypointReached || !fleetInTargetSystem(fleet, target))) {
				orderApproachHop(fleet, target, "catching up with the " + forceNoun()
						+ " of " + target.getName());
				continue;
			}
			SectorEntityToken destination = travelDestination(target);
			if (destination == null) continue;
			orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, destination, 1000f,
					"catching up with the " + forceNoun() + " of " + target.getName());
		}
	}

	protected void beginGather(MarketAPI target) {
		phase = Phase.GATHER;
		if (gatherStartTimestamp == 0L) {
			gatherStartTimestamp = Global.getSector().getClock().getTimestamp();
		}
		giveGatherWait(target);
		AntebellumModPlugin.log.info("Antebellum: invasion gathering at " + gatherName()
				+ " near " + (target != null ? target.getName() : targetId)
				+ ". Form-up wait " + (int) GATHER_WAIT_DAYS + " day, time limit "
				+ (int) GATHER_TIME_LIMIT_DAYS + " days.");
	}

	protected void beginApproach(MarketAPI target, boolean timedOut) {
		gatherTimedOut = timedOut;
		gatherCommitted.clear();
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (!timedOut || fleetAtGather(fleet, gatherPoint) || fightingAtGather(fleet)) {
				gatherCommitted.add(fleet);
			}
		}
		if (gatherCommitted.isEmpty() && lead() != null) gatherCommitted.add(lead());
		outerJumpOrdered.clear();
		phase = Phase.APPROACH;
		SectorEntityToken place = target != null ? target.getPrimaryEntity() : null;
		inSystemWaypoint = SAWHyperspaceGather.pickInSystemWaypoint(gatherPoint, place);
		waypointReached = inSystemWaypoint == null;
		int missing = missingGatherCount();
		String via = inSystemWaypoint != null
				? " by " + SAWHyperspaceGather.name(inSystemWaypoint) : "";
		if (timedOut) {
			AntebellumModPlugin.log.info("Antebellum: invasion gather time limit expired at " + gatherName()
					+ " with " + missing + " missing fleet" + (missing == 1 ? "" : "s")
					+ ". The arrived force is entering "
					+ (target != null ? target.getName() : targetId) + via
					+ ". Missing fleets stay assigned and keep traveling to catch up.");
		} else {
			AntebellumModPlugin.log.info("Antebellum: invasion gathered at " + gatherName()
					+ "; entering " + (target != null ? target.getName() : targetId) + via + ".");
		}
		giveApproachAssignments(target);
	}

	protected int missingGatherCount() {
		int missing = 0;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (!gatherCommitted.contains(fleet)) missing++;
		}
		return missing;
	}

	protected boolean gatherFinished(MarketAPI target) {
		if (gatherStartTimestamp == 0L) return false;
		float waited = Global.getSector().getClock().getElapsedDaysSince(gatherStartTimestamp);
		if (waited >= GATHER_TIME_LIMIT_DAYS) return true;
		if (mostForceMissing() || !forceGathered()) {
			gatherReadyTimestamp = 0L;
			return false;
		}
		if (gatherReadyTimestamp == 0L) {
			gatherReadyTimestamp = Global.getSector().getClock().getTimestamp();
		}
		return Global.getSector().getClock().getElapsedDaysSince(gatherReadyTimestamp) >= GATHER_WAIT_DAYS;
	}

	/** True when more than half of the living force is not yet at the gather point. */
	protected boolean mostForceMissing() {
		int living = 0;
		int arrived = 0;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			living++;
			if (fleetAtGather(fleet, gatherPoint) || fightingAtGather(fleet)) arrived++;
		}
		if (living == 0) return true;
		return (living - arrived) * 2 > living;
	}

	protected boolean forceGathered() {
		boolean any = false;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			any = true;
			if (!fleetAtGather(fleet, gatherPoint)) return false;
		}
		return any;
	}

	protected boolean anyFleetAtGather() {
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (fleetAlive(fleet) && !fleet.isEmpty() && fleetAtGather(fleet, gatherPoint)) return true;
		}
		return false;
	}

	protected boolean fightingAtGather(CampaignFleetAPI fleet) {
		if (!fleetAlive(fleet) || fleet.getBattle() == null || gatherPoint == null) return false;
		return fleet.getContainingLocation() == gatherPoint.getContainingLocation();
	}

	protected boolean fleetAtGather(CampaignFleetAPI fleet, SectorEntityToken gather) {
		if (!fleetAlive(fleet) || gather == null || gather.getContainingLocation() == null) return false;
		if (fleet.getContainingLocation() != gather.getContainingLocation()) return false;
		float reach = gather.getRadius() + fleet.getRadius() + HOLD_MARGIN;
		if (gather.isInHyperspace()) reach = Math.max(reach, GATHER_RANGE);
		return Misc.getDistance(fleet, gather) <= reach;
	}

	protected boolean fleetAtWaypoint(CampaignFleetAPI fleet) {
		if (!fleetAlive(fleet) || fleet.isEmpty()) return false;
		if (fleet.getBattle() != null && inSystemWaypoint != null
				&& fleet.getContainingLocation() == inSystemWaypoint.getContainingLocation()) {
			return SAWHyperspaceGather.fleetAtWaypoint(fleet, inSystemWaypoint, FIGHT_HOLD_RANGE);
		}
		return SAWHyperspaceGather.fleetAtWaypoint(fleet, inSystemWaypoint, HOLD_MARGIN);
	}

	protected boolean forceAtWaypoint() {
		if (inSystemWaypoint == null) return true;
		boolean any = false;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (catchingUp(fleet)) continue;
			any = true;
			if (!fleetAtWaypoint(fleet)) return false;
		}
		return any;
	}

	protected SectorEntityToken ensureGatherPoint(MarketAPI target) {
		if (gatherPoint != null && gatherPoint.getContainingLocation() != null) return gatherPoint;
		gatherPoint = pickGatherPoint(target);
		return gatherPoint;
	}

	/**
	 * Prefer a fringe hyperspace jump into the target system. That keeps the force outside
	 * until it has gathered. If no such jump exists, use the system hyperspace anchor, then
	 * an in-system fringe jump.
	 */
	protected SectorEntityToken pickGatherPoint(MarketAPI target) {
		return SAWHyperspaceGather.pick(target);
	}

	protected StarSystemAPI targetSystem(MarketAPI target) {
		if (target == null) return null;
		if (target.getStarSystem() != null) return target.getStarSystem();
		if (target.getPrimaryEntity() != null
				&& target.getPrimaryEntity().getContainingLocation() instanceof StarSystemAPI) {
			return (StarSystemAPI) target.getPrimaryEntity().getContainingLocation();
		}
		return null;
	}

	protected SectorEntityToken closestHyperJump(StarSystemAPI system, MarketAPI target) {
		if (system == null) return null;
		LocationAPI hyper = Global.getSector().getHyperspace();
		if (hyper == null) return null;
		List<SectorEntityToken> jumps = hyper.getJumpPoints();
		if (jumps == null) return null;
		SectorEntityToken best = null;
		float bestDist = Float.MAX_VALUE;
		for (int i = 0; i < jumps.size(); i++) {
			SectorEntityToken jump = jumps.get(i);
			if (!isFringeJump(jump) || !hyperJumpLeadsTo(jump, system)) continue;
			float dist = hyperDistance(jump, target);
			if (best == null || dist < bestDist) {
				best = jump;
				bestDist = dist;
			}
		}
		return best;
	}

	protected SectorEntityToken closestInSystemJump(StarSystemAPI system, MarketAPI target) {
		if (system == null) return null;
		List<SectorEntityToken> jumps = system.getJumpPoints();
		if (jumps == null) return null;
		SectorEntityToken planet = target != null ? target.getPrimaryEntity() : null;
		SectorEntityToken best = null;
		float bestDist = Float.MAX_VALUE;
		for (int i = 0; i < jumps.size(); i++) {
			SectorEntityToken jump = jumps.get(i);
			if (!isFringeJump(jump) || jump.getContainingLocation() != system) continue;
			float dist = planet != null ? Misc.getDistance(jump, planet) : 0f;
			if (best == null || dist < bestDist) {
				best = jump;
				bestDist = dist;
			}
		}
		return best;
	}

	protected boolean hyperJumpLeadsTo(SectorEntityToken jump, StarSystemAPI system) {
		if (!(jump instanceof JumpPointAPI) || system == null) return false;
		JumpPointAPI point = (JumpPointAPI) jump;
		if (point.getDestinationStarSystem() == system) return true;
		List<JumpPointAPI.JumpDestination> destinations = point.getDestinations();
		if (destinations == null) return false;
		for (int i = 0; i < destinations.size(); i++) {
			JumpPointAPI.JumpDestination destination = destinations.get(i);
			if (destination == null || destination.getDestination() == null) continue;
			if (destination.getDestination().getContainingLocation() == system) return true;
		}
		return false;
	}

	protected boolean isFringeJump(SectorEntityToken jump) {
		if (!(jump instanceof JumpPointAPI)) return false;
		JumpPointAPI point = (JumpPointAPI) jump;
		return !point.isStarAnchor() && !point.isGasGiantAnchor();
	}

	protected float hyperDistance(SectorEntityToken jump, MarketAPI target) {
		if (jump == null || jump.getLocation() == null) return Float.MAX_VALUE;
		if (target == null || target.getLocationInHyperspace() == null) return 0f;
		return Misc.getDistance(jump.getLocation(), target.getLocationInHyperspace());
	}

	protected String gatherName() {
		if (gatherPoint == null) return "the gather point";
		if (gatherPoint.getName() != null && gatherPoint.getName().length() > 0) return gatherPoint.getName();
		return gatherPoint.getId() != null ? gatherPoint.getId() : "the gather point";
	}

	protected void giveStationAttack(MarketAPI target) {
		if (target == null) return;
		if (fightingAttacker(target) != null) {
			joinOngoingFight(target);
			return;
		}
		CampaignFleetAPI lead = lead();
		CampaignFleetAPI station = Misc.getStationFleet(target);
		SectorEntityToken attackTarget = station;
		if (attackTarget == null && lead != null) attackTarget = Misc.getStationEntity(target, lead);
		if (attackTarget == null) attackTarget = target.getPrimaryEntity();
		if (attackTarget == null) return;
		orderLead(FleetAssignment.ATTACK_LOCATION, attackTarget, 1000f, "attacking the station at " + target.getName());
		orderEscorts();
	}

	protected void giveHold(MarketAPI target, float days, String action) {
		if (target == null || target.getPrimaryEntity() == null) return;
		if (fightingAttacker(target) != null) {
			joinOngoingFight(target);
			return;
		}
		orderLead(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity(), days, action + " " + target.getName());
		orderEscorts();
		clearForcePlanetOrbit();
	}

	protected void clearForcePlanetOrbit() {
		for (int i = 0; i < attackers.size(); i++) {
			clearPlanetOrbit(attackers.get(i));
		}
	}

	protected void giveReturnAssignments(MarketAPI source) {
		if (source == null || source.getPrimaryEntity() == null) {
			despawnAttackers();
			return;
		}
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty() || fleet.getBattle() != null) continue;
			if (isResupplying(fleet)) continue;
			if (assignmentIs(fleet, FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source.getPrimaryEntity())) continue;
			if (fleet.getOrbit() != null) fleet.setOrbit(null);
			fleet.clearAssignments();
			holdMissionCourse(fleet);
			fleet.addAssignment(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source.getPrimaryEntity(), 1000f,
					"returning to " + source.getName());
			fleet.setNoAutoDespawn(Boolean.FALSE);
		}
	}

	protected void orderLead(FleetAssignment assignment, SectorEntityToken target, float days, String text) {
		orderFleet(lead(), assignment, target, days, text);
	}

	protected void orderFleet(CampaignFleetAPI fleet, FleetAssignment assignment, SectorEntityToken target,
			float days, String text) {
		if (!fleetAlive(fleet) || target == null || fleet.getBattle() != null) return;
		keepInvasionAssignment(fleet, travelingOrGathering());
		if (isResupplying(fleet)) return;
		if (assignmentIs(fleet, assignment, target)) return;
		if (fleet.getOrbit() != null) fleet.setOrbit(null);
		fleet.clearAssignments();
		fleet.addAssignment(assignment, target, days, text);
	}

	/**
	 * Fleets that are not in the fight move to a fighting fleet.
	 * Leaving them on a wait or follow order while others fight can stall the invasion.
	 */
	protected void joinOngoingFight(MarketAPI target) {
		CampaignFleetAPI fighting = fightingAttacker(target);
		if (fighting == null) return;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (fleet == fighting || !fleetAlive(fleet) || fleet.getBattle() != null) continue;
			holdMissionCourse(fleet);
			if (isResupplying(fleet)) continue;
			orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, fighting, 1000f, "joining the invasion fight");
		}
	}

	protected CampaignFleetAPI fightingNearTarget(MarketAPI target) {
		if (target == null || target.getPrimaryEntity() == null) return null;
		SectorEntityToken planet = target.getPrimaryEntity();
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.getBattle() == null) continue;
			if (fleet.getContainingLocation() != planet.getContainingLocation()) continue;
			if (fightNearPlanet(fleet, target)) return fleet;
		}
		return null;
	}

	/** A fighting invasion fleet, preferring one already near the target. */
	protected CampaignFleetAPI fightingAttacker(MarketAPI target) {
		CampaignFleetAPI near = fightingNearTarget(target);
		if (near != null) return near;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (fleetAlive(fleet) && fleet.getBattle() != null) return fleet;
		}
		return null;
	}

	protected void orderEscorts() {
		MarketAPI target = market(targetId);
		if (fightingAttacker(target) != null) {
			joinOngoingFight(target);
			return;
		}
		CampaignFleetAPI lead = lead();
		if (lead == null) return;
		FleetAssignmentDataAPI leadOrder = lead.getCurrentAssignment();
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (fleet == lead || !fleetAlive(fleet) || fleet.getBattle() != null) continue;
			holdMissionCourse(fleet);
			if (isResupplying(fleet)) continue;
			if (!escortWithLead(fleet, lead) || lead.getBattle() != null) {
				orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, lead, 1000f, "following the invasion force");
				continue;
			}
			if (leadOrder != null && leadOrder.getTarget() != null) {
				orderFleet(fleet, leadOrder.getAssignment(), leadOrder.getTarget(), 1000f, leadOrder.getActionText());
			}
		}
	}

	protected boolean escortWithLead(CampaignFleetAPI fleet, CampaignFleetAPI lead) {
		if (!fleetAlive(fleet) || !fleetAlive(lead)) return false;
		if (fleet.getContainingLocation() != lead.getContainingLocation()) return false;
		float reach = ESCORT_RANGE + fleet.getRadius() + lead.getRadius();
		return Misc.getDistance(fleet, lead) <= reach;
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

	protected boolean leadNeedsOrder(FleetAssignment assignment, SectorEntityToken target) {
		CampaignFleetAPI lead = lead();
		if (!fleetAlive(lead) || lead.getBattle() != null) return false;
		holdMissionCourse(lead);
		if (isResupplying(lead)) return false;
		return !assignmentIs(lead, assignment, target);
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
		keepForceAssigned(travelingOrGathering() || phase == Phase.PREP);
		tickDefenders(days);

		MarketAPI source = findMarket(sourceId);
		MarketAPI target = findMarket(targetId);
		if (nukeStarted) {
			tickNuke(source, target);
			maybeFinish();
			return;
		}
		if (!marketPresent(source) || !marketPresent(target)) {
			endBecauseMarketsGone(source, target);
			return;
		}
		if (phase != Phase.DONE && phase != Phase.RETURN && phase != Phase.OCCUPY
				&& defenderFactionId != null && !defenderFactionId.equals(target.getFactionId())) {
			fail(target.getName() + " is no longer owned by the defending faction.");
			finishFleets(source);
			return;
		}

		if (phase != Phase.DONE && phase != Phase.RETURN && phase != Phase.OCCUPY) {
			if (!forceAlive()) {
				fail("The " + forceNoun() + " force was destroyed.");
				finishFleets(source);
				return;
			}
			if (remainingFP() <= attackerSpawnFP * MOSTLY_DESTROYED_FRACTION) {
				fail("The " + forceNoun() + " force was mostly destroyed.");
				phase = Phase.RETURN;
				giveReturnAssignments(source);
				return;
			}
		}

		holdDestroyedStation(target);
		noteFightReturn(target);

		if (forceInBattle()) {
			if (phase == Phase.PREP) {
				return;
			}
			if (!travelingOrGathering()) {
				joinOngoingFight(target);
			}
			if (phase == Phase.APPROACH && !forceNearTarget(target)) {
				giveApproachAssignments(target);
				return;
			}
		}

		switch (phase) {
		case PREP:
			if (Global.getSector().getClock().getElapsedDaysSince(startTimestamp) >= prepDays) {
				beginTravel(target);
			} else if (leadNeedsOrder(FleetAssignment.ORBIT_PASSIVE, source.getPrimaryEntity())) {
				givePrepAssignments(source);
			} else {
				orderEscorts();
			}
			break;
		case TRAVEL:
			if (ensureGatherPoint(target) == null) {
				beginApproach(target, false);
			} else if (anyFleetAtGather()) {
				beginGather(target);
			} else {
				giveGatherTravel(target);
			}
			break;
		case GATHER:
			if (ensureGatherPoint(target) == null) {
				beginApproach(target, false);
			} else if (gatherFinished(target)) {
				boolean timedOut = !forceGathered()
						&& Global.getSector().getClock().getElapsedDaysSince(gatherStartTimestamp) >= GATHER_TIME_LIMIT_DAYS;
				beginApproach(target, timedOut);
			} else {
				giveGatherWait(target);
			}
			break;
		case APPROACH:
			markJoined(target);
			orderCatchUp(target);
			if (!waypointReached && inSystemWaypoint != null) {
				if (forceAtWaypoint()) {
					waypointReached = true;
					AntebellumModPlugin.log.info("Antebellum: " + logKind() + " regrouped at "
							+ SAWHyperspaceGather.name(inSystemWaypoint)
							+ "; traveling to " + target.getName() + ".");
				}
				giveApproachAssignments(target);
				break;
			}
			if (forceNearTarget(target)) {
				beginAtPlanet(target);
			} else if (leadNearTarget(target)) {
				holdLeadForEscorts(target);
				giveApproachAssignments(target);
			} else {
				giveApproachAssignments(target);
			}
			break;
		case STATION:
			markJoined(target);
			orderCatchUp(target);
			if (!forceHoldingPlanet(target)) {
				fail("The " + forceNoun() + " force was driven off " + target.getName() + ".");
				finishFleets(source);
				return;
			}
			if (readyForBombardment(target)) {
				beginBombardHold(target);
			} else if (stationCanFight(target)) {
				CampaignFleetAPI station = Misc.getStationFleet(target);
				if (leadNeedsOrder(FleetAssignment.ATTACK_LOCATION, station)) {
					giveStationAttack(target);
				} else {
					orderEscorts();
				}
			} else {
				waitToBombard(target);
			}
			break;
		case BOMBARD:
			markJoined(target);
			orderCatchUp(target);
			if (!forceHoldingPlanet(target)) {
				fail("The " + forceNoun() + " force was driven off " + target.getName() + ".");
				finishFleets(source);
				return;
			}
			if (!readyForBombardment(target)) {
				pauseHoldClock(true, false, false);
				waitToBombard(target);
				break;
			}
			resumeHoldClock(true, false, false);
			if (leadNeedsOrder(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
				giveHold(target, BOMBARD_DAYS + 1f, "bombarding");
			} else {
				orderEscorts();
				clearForcePlanetOrbit();
			}
			if (Global.getSector().getClock().getElapsedDaysSince(bombardStartTimestamp) >= BOMBARD_DAYS) {
				attemptBombard(target, source);
			}
			break;
		case NUKE:
			tickNuke(source, target);
			break;
		case SATURATE:
			markJoined(target);
			orderCatchUp(target);
			if (!forceHoldingPlanet(target)) {
				fail("The strategic bombing of " + target.getName() + " was interrupted before saturation finished.");
				finishFleets(source);
				return;
			}
			if (!readyForBombardment(target)) {
				pauseHoldClock(false, true, false);
				waitToBombard(target);
				break;
			}
			resumeHoldClock(false, true, false);
			if (leadNeedsOrder(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
				giveHold(target, SATURATION_DAYS + 1f, "saturating");
			} else {
				orderEscorts();
				clearForcePlanetOrbit();
			}
			playSaturationBombardment(target);
			if (Global.getSector().getClock().getElapsedDaysSince(saturateStartTimestamp) >= SATURATION_DAYS) {
				finishStrategicBombing(target);
			}
			break;
		case INVADE:
			markJoined(target);
			orderCatchUp(target);
			if (!forceHoldingPlanet(target)) {
				fail("The " + (pacify ? "pacification" : "invasion") + " of " + target.getName() + " was interrupted.");
				finishFleets(source);
				return;
			}
			if (!readyForBombardment(target)) {
				pauseHoldClock(false, false, true);
				waitToBombard(target);
				break;
			}
			resumeHoldClock(false, false, true);
			if (leadNeedsOrder(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
				giveHold(target, invadeDays + 1f, holdAction());
			} else {
				orderEscorts();
				clearForcePlanetOrbit();
			}
			playInvasionBombardment(target);
			if (Global.getSector().getClock().getElapsedDaysSince(invadeStartTimestamp) >= invadeDays) {
				if (pacify) finishPacify(target);
				else capture(target);
			}
			break;
		case OCCUPY:
			if (!forcePresent()) {
				completeReturn();
				return;
			}
			if (Global.getSector().getClock().getElapsedDaysSince(occupyStartTimestamp) < OCCUPY_DAYS) {
				if (leadNeedsOrder(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
					giveHold(target, OCCUPY_DAYS + 1f, "holding");
				} else {
					orderEscorts();
					clearForcePlanetOrbit();
				}
			} else {
				landForce(target.getPrimaryEntity());
			}
			break;
		case RETURN:
			if (!forcePresent()) {
				completeReturn();
			} else if (!marketPresent(source)) {
				despawnAttackers();
			} else {
				giveReturnAssignments(source);
			}
			break;
		case DONE:
			maybeFinish();
			break;
		}

		maybeFinish();
	}

	protected boolean forcePresent() {
		for (int i = 0; i < attackers.size(); i++) {
			if (!SAWFleetDespawn.finished(attackers.get(i))) return true;
		}
		return false;
	}

	protected void landForce(SectorEntityToken planet) {
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (SAWFleetDespawn.needsLandingOrder(fleet, planet)) {
				SAWFleetDespawn.into(fleet, planet);
			}
		}
	}

	protected void holdLeadForEscorts(MarketAPI target) {
		if (fightingAttacker(target) != null) {
			joinOngoingFight(target);
			return;
		}
		CampaignFleetAPI lead = lead();
		SectorEntityToken destination = target != null ? target.getPrimaryEntity() : null;
		if (!fleetAlive(lead) || destination == null || lead.getBattle() != null) return;
		if (lead.getContainingLocation() != destination.getContainingLocation()) return;
		if (leadNeedsOrder(FleetAssignment.ORBIT_PASSIVE, destination)) {
			orderLead(FleetAssignment.ORBIT_PASSIVE, destination, 2f,
					"waiting for the " + forceNoun() + " force at " + target.getName());
		}
		clearPlanetOrbit(lead);
	}

	protected void tickDefenders(float days) {
		if (defendersReleased) {
			finishDefenderRelease();
			return;
		}
		MarketAPI target = findMarket(targetId);
		boolean expired = Global.getSector().getClock().getElapsedDaysSince(defenderSpawnTimestamp) >= DEFENDER_LIFETIME_DAYS;
		for (int i = 0; i < defenders.size(); i++) {
			CampaignFleetAPI fleet = defenders.get(i);
			if (!fleetAlive(fleet)) {
				defenders.set(i, null);
				continue;
			}
			if (!marketPresent(target)) {
				despawnFleet(fleet);
				defenders.set(i, null);
				continue;
			}
			if (expired) {
				SAWFleetDespawn.into(fleet, target.getPrimaryEntity());
				defenders.set(i, null);
				continue;
			}
			if (fleet.getBattle() != null) continue;
			holdMissionCourse(fleet);
			if (isResupplying(fleet)) continue;
			if (!defenderNearTarget(fleet, target)) {
				if (!assignmentIs(fleet, FleetAssignment.GO_TO_LOCATION, target.getPrimaryEntity())) {
					giveDefenderTravel(fleet, target);
				}
				continue;
			}
			if (!assignmentIs(fleet, FleetAssignment.ORBIT_AGGRESSIVE, target.getPrimaryEntity())
					&& !assignmentIs(fleet, FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
				giveDefenderOrbit(fleet, target);
			} else {
				clearPlanetOrbit(fleet);
			}
			limitDefenderPursuit(fleet, target);
		}
	}

	protected boolean defenderNearTarget(CampaignFleetAPI fleet, MarketAPI target) {
		return inPlanetRange(fleet, target) || holdingPlanet(fleet, target);
	}

	protected void limitDefenderPursuit(CampaignFleetAPI defender, MarketAPI target) {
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

	/**
	 * A destroyed battlestation repairs in half its build time, 60 days for a battlestation.
	 * While the invasion is holding the planet, that repair clock is paused. If the station
	 * comes back anyway, it is disrupted again.
	 */
	protected void holdDestroyedStation(MarketAPI target) {
		if (phase != Phase.STATION && phase != Phase.BOMBARD && phase != Phase.SATURATE && phase != Phase.INVADE
				&& phase != Phase.NUKE && phase != Phase.OCCUPY) {
			return;
		}
		if (stationCanFight(target)) return;
		Industry industry = Misc.getStationIndustry(target);
		if (industry == null) return;
		if (!industry.isDisrupted()) {
			OrbitalStation.disrupt(industry);
			if (!stationHoldLogged) {
				AntebellumModPlugin.log.info("Antebellum: " + logKind() + " kept the station at " + target.getName()
						+ " from returning while the planet is held.");
				stationHoldLogged = true;
			}
		}
		float days = industry.getDisruptedDays();
		if (days <= 0f) return;
		if (pausedStationDays < 0f || days > pausedStationDays) {
			pausedStationDays = days;
			if (!stationHoldLogged) {
				AntebellumModPlugin.log.info("Antebellum: " + logKind() + " paused station repairs at " + target.getName()
						+ " with " + (int) pausedStationDays + " days left.");
				stationHoldLogged = true;
			}
		} else if (days + 0.05f < pausedStationDays) {
			industry.setDisrupted(pausedStationDays);
		}
	}

	protected void beginAtPlanet(MarketAPI target) {
		if (readyForBombardment(target)) {
			stationFightStarted = false;
			if (!stationCanFight(target)) {
				AntebellumModPlugin.log.info("Antebellum: " + logKind() + " found no fighting station at " + target.getName()
						+ "; skipping the station fight.");
			}
			beginBombardHold(target);
			return;
		}
		phase = Phase.STATION;
		if (stationCanFight(target)) {
			stationFightStarted = true;
			giveStationAttack(target);
			AntebellumModPlugin.log.info("Antebellum: " + logKind() + " engaging station at " + target.getName());
			return;
		}
		stationFightStarted = false;
		AntebellumModPlugin.log.info("Antebellum: " + logKind() + " found no fighting station at " + target.getName()
				+ "; skipping the station fight.");
		waitToBombard(target);
	}

	/**
	 * Bombardment, including the vanilla glow, starts only after any station fight is over,
	 * the attacking force has won the local battle, and the fleets are orbiting the planet.
	 * A world with no station, such as Raesvelg, still has to wait out the defender fight.
	 */
	protected boolean readyForBombardment(MarketAPI target) {
		if (target == null || target.getPrimaryEntity() == null) return false;
		if (stationCanFight(target)) return false;
		if (forceInBattle()) return false;
		return forceOnTightHold(target);
	}

	protected void waitToBombard(MarketAPI target) {
		if (target == null) return;
		if (!bombardWaitLogged) {
			AntebellumModPlugin.log.info("Antebellum: " + logKind() + " waiting to bombard " + target.getName()
					+ " until the fight is won and the force is orbiting the planet.");
			bombardWaitLogged = true;
		}
		if (fightingAttacker(target) != null) {
			joinOngoingFight(target);
			return;
		}
		giveHold(target, 2f, "holding");
	}

	protected void pauseHoldClock(boolean bombard, boolean saturate, boolean invade) {
		long now = Global.getSector().getClock().getTimestamp();
		if (bombard && bombardPauseTimestamp == 0L) bombardPauseTimestamp = now;
		if (saturate && saturatePauseTimestamp == 0L) saturatePauseTimestamp = now;
		if (invade && invadePauseTimestamp == 0L) invadePauseTimestamp = now;
	}

	protected void resumeHoldClock(boolean bombard, boolean saturate, boolean invade) {
		long now = Global.getSector().getClock().getTimestamp();
		if (bombard && bombardPauseTimestamp != 0L) {
			bombardStartTimestamp += now - bombardPauseTimestamp;
			bombardPauseTimestamp = 0L;
		}
		if (saturate && saturatePauseTimestamp != 0L) {
			saturateStartTimestamp += now - saturatePauseTimestamp;
			saturatePauseTimestamp = 0L;
		}
		if (invade && invadePauseTimestamp != 0L) {
			invadeStartTimestamp += now - invadePauseTimestamp;
			invadePauseTimestamp = 0L;
		}
	}

	protected void beginBombardHold(MarketAPI target) {
		phase = Phase.BOMBARD;
		bombardStartTimestamp = Global.getSector().getClock().getTimestamp();
		bombardPauseTimestamp = 0L;
		bombardWaitLogged = false;
		giveHold(target, BOMBARD_DAYS + 1f, "bombarding");
	}

	protected void attemptBombard(MarketAPI target, MarketAPI source) {
		if (bombardAttempted) return;
		if (!readyForBombardment(target)) return;
		bombardAttempted = true;

		if (!strongEnoughToBombard()) {
			fail("The " + forceNoun() + " force was below half its spawn strength ("
					+ (int) remainingFP() + " of " + (int) attackerSpawnFP
					+ " FP) and did not bombard " + target.getName() + ".");
			phase = Phase.RETURN;
			giveReturnAssignments(source);
			return;
		}

		FactionAPI faction = Global.getSector().getFaction(attackerFactionId);
		if (faction == null || target.getPrimaryEntity() == null) {
			fail("Tactical bombardment of " + target.getName() + " could not start.");
			phase = Phase.RETURN;
			giveReturnAssignments(source);
			return;
		}

		String hit = describeBombardTargets(target);
		new MarketCMD(target.getPrimaryEntity()).doBombardment(faction, BombardType.TACTICAL);
		SAWWarScoreListener.scoreTacticalBombardment(target);
		String stationNote = stationFightStarted ? " after defeating the station" : " with no station fight";
		String bombard = (strategicBombing ? "Strategic bombing force" : "Invasion force")
				+ " bombarded " + target.getName() + stationNote + ". Disrupted " + hit + ".";
		AntebellumModPlugin.log.info("Antebellum: " + logKind() + " " + bombard);
		postMessage(bombard, false);
		if (strategicBombing) beginSaturate(target);
		else if (nuke) beginNuke(target, source);
		else beginInvade(target);
	}

	protected void beginSaturate(MarketAPI target) {
		phase = Phase.SATURATE;
		saturateStartTimestamp = Global.getSector().getClock().getTimestamp();
		saturatePauseTimestamp = 0L;
		giveHold(target, SATURATION_DAYS + 1f, "saturating");
		playSaturationBombardment(target);
		String text = attackerFactionName() + " strategic bombing force is saturating " + target.getName()
				+ ". The saturation lasts " + (int) SATURATION_DAYS + " days.";
		AntebellumModPlugin.log.info("Antebellum: strategic bombing " + text);
		postMessage(text, false);
	}

	protected void playSaturationBombardment(MarketAPI target) {
		if (target == null || target.getPrimaryEntity() == null) return;
		if (!readyForBombardment(target)) return;
		SectorEntityToken planet = target.getPrimaryEntity();
		int running = 0;
		if (planet.getScripts() != null) {
			for (EveryFrameScript script : planet.getScripts()) {
				if (script instanceof MarketCMD.BombardmentAnimation && !script.isDone()) running++;
			}
		}
		while (running < SATURATION_VISUAL_COPIES) {
			MarketCMD.addBombardVisual(planet);
			running++;
			if (!planet.isInCurrentLocation()) return;
		}
	}

	/**
	 * Success effects apply only after the saturation hold finishes.
	 * Nachiketa is decivilized. Eochu Bres is disrupted and loses its mirrors.
	 * An experimental coda can keep those mirrors for a short bombardment while they close toward the planet.
	 * Once those mirrors are gone, Eochu Bres gains the vanilla Cold condition.
	 */
	protected void finishStrategicBombing(MarketAPI target) {
		if (target == null) return;
		String error;
		if (SAWStrategicBombingEffects.MARKET_NACHIKETA.equals(target.getId())) {
			error = SAWStrategicBombingEffects.applyNachiketa(target);
		} else if (SAWStrategicBombingEffects.MARKET_EOCHU.equals(target.getId())) {
			error = SAWStrategicBombingEffects.applyEochu(target);
		} else {
			error = "Strategic bombing has no success effects for " + target.getName() + ".";
		}
		if (error != null) {
			fail(error);
			phase = Phase.RETURN;
			giveReturnAssignments(market(sourceId));
			return;
		}
		SAWDevastationScore.addSaturationBombardment(target);
		standDownDefenders();
		succeeded = true;
		outcome = attackerFactionName() + " completed strategic bombing of " + target.getName() + ".";
		AntebellumModPlugin.log.info("Antebellum: " + outcome);
		postMessage(outcome + " " + attackerFactionName() + " gains " + successPoints + " war points.", false);
		awardSpecialSuccess(target);
		SAWWarBarEvents.noteMissionFinished(target.getId(), true, true, attackerFactionId, defenderFactionId);
		phase = Phase.RETURN;
		giveReturnAssignments(market(sourceId));
	}

	protected void beginNuke(MarketAPI target, MarketAPI source) {
		if (target == null || !(target.getPrimaryEntity() instanceof PlanetAPI)) {
			fail("The strike on " + targetPlanetName() + " could not destroy the planet.");
			phase = Phase.RETURN;
			giveReturnAssignments(source);
			return;
		}
		PlanetAPI planet = (PlanetAPI) target.getPrimaryEntity();
		if (planet.getMarket() == null || target.isPlanetConditionMarketOnly()) {
			fail("The strike on " + target.getName() + " found no colony to destroy.");
			phase = Phase.RETURN;
			giveReturnAssignments(source);
			return;
		}
		String previousId = target.getFactionId();
		SAWWarScoreListener.scoreLocationLoss(target, previousId);
		String error = SAWAztlanNukeEffects.startNuke(planet, target.getId());
		if (error != null) {
			fail(error);
			phase = Phase.RETURN;
			giveReturnAssignments(source);
			return;
		}
		nukeStarted = true;
		succeeded = true;
		failed = false;
		phase = Phase.NUKE;
		outcome = attackerFactionName() + " destroyed " + target.getName() + ".";
		AntebellumModPlugin.log.info("Antebellum: " + logKind() + " " + outcome);
		postMessage(outcome, false);
		if (successPoints > 0) {
			postMessage(attackerFactionName() + " gains " + successPoints
					+ " extra war points for destroying " + target.getName() + ".", false);
		}
		awardSpecialSuccess(target);
		giveHold(target, 2f, "striking");
	}

	protected void tickNuke(MarketAPI source, MarketAPI target) {
		PlanetAPI planet = null;
		if (target != null && target.getPrimaryEntity() instanceof PlanetAPI) {
			planet = (PlanetAPI) target.getPrimaryEntity();
		} else {
			SectorEntityToken token = Global.getSector().getEntityById(targetId);
			if (token instanceof PlanetAPI) planet = (PlanetAPI) token;
		}
		if (planet != null) SAWAztlanNukeEffects.replaceSindriaDescription(planet);
		if (SAWAztlanNukeEffects.explosionRunning(planet)) {
			if (target != null && forceAlive() && !forceInBattle()) {
				if (leadNeedsOrder(FleetAssignment.ORBIT_PASSIVE, target.getPrimaryEntity())) {
					giveHold(target, 2f, "striking");
				} else {
					orderEscorts();
					clearForcePlanetOrbit();
				}
			}
			return;
		}
		SAWAztlanNukeEffects.applyAftermath(targetId);
		if (planet != null) standDownDefenders();
		phase = Phase.RETURN;
		if (forceAlive()) giveReturnAssignments(source);
		else completeReturn();
	}

	protected void beginInvade(MarketAPI target) {
		phase = Phase.INVADE;
		invadeStartTimestamp = Global.getSector().getClock().getTimestamp();
		invadePauseTimestamp = 0L;
		giveHold(target, invadeDays + 1f, holdAction());
		playInvasionBombardment(target);
		String text = attackerFactionName() + " invasion force is " + holdAction() + " " + target.getName()
				+ ". The hold lasts " + (int) invadeDays + " days.";
		AntebellumModPlugin.log.info("Antebellum: " + logKind() + " " + text);
		postMessage(text, false);
	}

	protected String holdAction() {
		return pacify ? "pacifying" : "invading";
	}

	protected String travelVerb() {
		if (strategicBombing) return "strategically bomb";
		if (nuke) return "strike";
		if (pacify) return "pacify";
		return "invade";
	}

	protected String forceNoun() {
		if (strategicBombing) return "strategic bombing";
		if (nuke) return "strike";
		if (pacify) return "pacification";
		return "invasion";
	}

	protected String logKind() {
		return forceNoun();
	}

	/**
	 * Vanilla bombardment glow. Visual only: the tactical disruption already happened before the invasion hold.
	 * {@link MarketCMD#addBombardVisual} plays only while the planet is in the player's current location.
	 */
	protected void playInvasionBombardment(MarketAPI target) {
		if (target == null || target.getPrimaryEntity() == null) return;
		if (!readyForBombardment(target)) return;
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
		String previousId = target.getFactionId();
		String previous = factionDisplayName(previousId);
		SDResolution.changeFaction(target, captureFactionId, null, 0);
		if (target.getPrimaryEntity() != null) target.getPrimaryEntity().setFaction(captureFactionId);
		settlePirateCapture(target);
		standDownDefenders();
		succeeded = true;
		outcome = factionDisplayName(captureFactionId) + " took " + target.getName() + " from " + previous + ".";
		AntebellumModPlugin.log.info("Antebellum: " + logKind() + " " + outcome);
		postMessage(outcome, false);
		SAWWarScoreListener.scoreLocationLoss(target, previousId);
		if (successPoints > 0) {
			postMessage(attackerFactionName() + " gains " + successPoints
					+ " extra war points for taking " + target.getName() + ".", false);
		}
		awardSpecialSuccess(target);
		SAWWarBarEvents.noteMissionFinished(target.getId(), false, true, attackerFactionId, defenderFactionId);
		beginOccupy(target);
	}

	/**
	 * Pacification uses the invasion hold, then leaves the market with its current owner.
	 * The attackers return to the source instead of despawning at the planet.
	 */
	protected void finishPacify(MarketAPI target) {
		if (target == null) return;
		standDownDefenders();
		succeeded = true;
		outcome = attackerFactionName() + " pacified " + target.getName()
				+ ". " + target.getName() + " stays with " + factionDisplayName(target.getFactionId()) + ".";
		AntebellumModPlugin.log.info("Antebellum: " + logKind() + " " + outcome);
		postMessage(outcome + " " + attackerFactionName() + " gains " + successPoints + " war points.", false);
		awardSpecialSuccess(target);
		phase = Phase.RETURN;
		giveReturnAssignments(market(sourceId));
	}

	protected void awardSpecialSuccess(MarketAPI target) {
		if (specialScoreApplied || successPoints <= 0 || target == null) return;
		specialScoreApplied = true;
		String place = target.getName() != null ? target.getName() : target.getId();
		String verb = strategicBombing ? "strategically bombed" : nuke ? "destroyed" : pacify ? "pacified" : "took";
		SAWWarScoreListener.scoreSpecialMission(attackerFactionId, successPoints, place,
				attackerFactionName() + " " + verb + " " + place + ".",
				attackerFactionName() + " gained " + successPoints + " war points for the "
						+ (strategicBombing ? "strategic bombing" : "special mission") + " at " + place + ".");
	}

	/**
	 * Pirate Tibicena is not a free port and does not keep the commerce industry.
	 * Both hurt stability enough that the captured world is likely to decivilize.
	 */
	protected void settlePirateCapture(MarketAPI target) {
		if (target == null || !Factions.PIRATES.equals(captureFactionId)) return;
		if ("tibicena".equals(target.getId())) {
			target.setFreePort(false);
			if (target.hasIndustry("commerce")) {
				target.removeIndustry("commerce", MarketAPI.MarketInteractionMode.REMOTE, false);
			}
			target.reapplyIndustries();
			AntebellumModPlugin.log.info("Antebellum: pirate Tibicena is no longer a free port and has no commerce industry in Mayasura.");
			return;
		}
		target.setFreePort(true);
	}

	protected void beginOccupy(MarketAPI target) {
		phase = Phase.OCCUPY;
		occupyStartTimestamp = Global.getSector().getClock().getTimestamp();
		giveHold(target, OCCUPY_DAYS + 1f, "holding");
		AntebellumModPlugin.log.info("Antebellum: " + logKind() + " force holding " + target.getName()
				+ " for " + (int) OCCUPY_DAYS + " days before despawning there.");
	}

	protected boolean strongEnoughToBombard() {
		if (!forceAlive()) return false;
		return remainingFP() >= attackerSpawnFP * BOMBARD_STRENGTH_FRACTION;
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
		if (failed) return;
		failed = true;
		succeeded = false;
		outcome = describeFailure(targetPlanetName(), attackerFactionName(), reason, strategicBombing);
		AntebellumModPlugin.log.info("Antebellum: " + outcome);
		postMessage(outcome, true);
		if (failPoints > 0 && !specialScoreApplied) {
			postMessage(attackerFactionName() + " loses " + failPoints
					+ " war points because the "
					+ (strategicBombing ? "strategic bombing" : "special mission")
					+ " at " + targetPlanetName() + " failed.", true);
		}
		awardSpecialFailure();
		SAWWarBarEvents.noteMissionFinished(targetId, strategicBombing, false, attackerFactionId, defenderFactionId);
		standDownDefenders();
	}

	protected void awardSpecialFailure() {
		if (specialScoreApplied || failPoints <= 0) return;
		specialScoreApplied = true;
		String place = targetPlanetName();
		SAWWarScoreListener.scoreSpecialMissionFailure(attackerFactionId, failPoints, place,
				attackerFactionName() + " failed the "
						+ (strategicBombing ? "strategic bombing" : "special mission") + " at " + place + ".",
				attackerFactionName() + " lost " + failPoints + " war points because the "
						+ (strategicBombing ? "strategic bombing" : "special mission") + " at "
						+ place + " failed.");
	}

	protected String targetPlanetName() {
		MarketAPI target = market(targetId);
		if (target != null && target.getName() != null) return target.getName();
		return targetId != null ? targetId : "unknown planet";
	}

	public static String spawnFailure(String targetKey, String factionId, String reason) {
		return spawnFailure(targetKey, factionId, reason, false);
	}

	public static String spawnFailure(String targetKey, String factionId, String reason, boolean bombing) {
		String planet = targetKey != null ? targetKey : "unknown planet";
		MarketAPI target = findMarket(targetKey);
		if (target != null && target.getName() != null) planet = target.getName();
		String message = describeFailure(planet, factionDisplayName(factionId), reason, bombing);
		AntebellumModPlugin.log.info("Antebellum: " + message);
		return message;
	}

	public static String describeFailure(String planet, String faction, String reason) {
		return describeFailure(planet, faction, reason, false);
	}

	public static String describeFailure(String planet, String faction, String reason, boolean bombing) {
		if (bombing) {
			return "Strategic bombing failed at " + planet + ", attacking faction " + faction + ": " + reason;
		}
		return "Invasion failed at " + planet + ", invading faction " + faction + ": " + reason;
	}

	protected static String factionDisplayName(String factionId) {
		if (factionId == null) return "unknown faction";
		FactionAPI faction = Global.getSector().getFaction(factionId);
		return faction != null ? faction.getDisplayName() : factionId;
	}

	protected void finishFleets(MarketAPI source) {
		phase = Phase.RETURN;
		if (forceAlive()) {
			giveReturnAssignments(source);
		} else {
			completeReturn();
		}
	}

	protected boolean marketPresent(MarketAPI market) {
		return market != null && market.getPrimaryEntity() != null;
	}

	/**
	 * A missing source or target must end the invasion once. Surviving attackers return when the
	 * source still exists, and despawn when it does not. A destroyed target stands defenders down.
	 */
	protected void endBecauseMarketsGone(MarketAPI source, MarketAPI target) {
		if (!succeeded) fail("Target or source market disappeared.");
		if (!marketPresent(target)) despawnDefenders();
		else standDownDefenders();
		if (phase != Phase.DONE) {
			phase = Phase.RETURN;
			if (marketPresent(source) && forceAlive()) {
				giveReturnAssignments(source);
			} else {
				despawnAttackers();
			}
		}
		if (!forcePresent()) completeReturn();
		maybeFinish();
	}

	protected void completeReturn() {
		phase = Phase.DONE;
		maybeFinish();
	}

	protected void abortBecauseWarEnded() {
		if (done) return;
		if (nukeStarted) {
			outcome = attackerFactionName() + " destroyed " + targetPlanetName() + ".";
			AntebellumModPlugin.log.info("Antebellum: war ended after the strike on " + targetPlanetName()
					+ "; the destroyed capital is left as it is.");
			SAWAztlanNukeAftermathScript.ensure(targetId);
		} else {
			outcome = describeFailure(targetPlanetName(), attackerFactionName(),
					strategicBombing ? "War ended; strategic bombing cancelled." : "War ended; invasion cancelled.",
					strategicBombing);
			AntebellumModPlugin.log.info("Antebellum: " + outcome);
			SAWWarBarEvents.noteMissionFinished(targetId, strategicBombing, succeeded, attackerFactionId, defenderFactionId);
		}
		despawnAttackers();
		despawnDefenders();
		done = true;
		Global.getSector().getMemoryWithoutUpdate().unset(MEM_ACTIVE);
	}

	protected void maybeFinish() {
		if (phase != Phase.DONE) return;
		if (anyDefenderAlive()) return;
		if (forcePresent()) return;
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

	protected boolean forceNearTarget(MarketAPI target) {
		if (target == null) return false;
		boolean any = false;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (catchingUp(fleet)) continue;
			any = true;
			if (!fleetNearTarget(fleet, target)) return false;
		}
		return any;
	}

	protected boolean catchingUp(CampaignFleetAPI fleet) {
		if (!gatherTimedOut || !fleetAlive(fleet) || fleet.isEmpty()) return false;
		if (joinedPlanet.contains(fleet) || gatherCommitted.contains(fleet)) return false;
		return true;
	}

	protected void markJoined(MarketAPI target) {
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (fleetNearTarget(fleet, target) || holdingPlanet(fleet, target)) {
				if (!joinedPlanet.contains(fleet)) joinedPlanet.add(fleet);
			}
		}
	}

	protected boolean leadNearTarget(MarketAPI target) {
		return fleetNearTarget(lead(), target);
	}

	/**
	 * Arrival uses the same hold distance as the invasion itself. Contact range is tighter than a
	 * fleet's orbit, so a force that had just destroyed the station could sit outside contact
	 * range and keep switching between traveling to the planet and waiting for its escorts.
	 */
	protected boolean fleetNearTarget(CampaignFleetAPI fleet, MarketAPI target) {
		return holdingPlanet(fleet, target) || inStationRange(fleet, target) || presentDuringFight(fleet, target);
	}

	protected boolean forceHoldingPlanet(MarketAPI target) {
		boolean any = false;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (catchingUp(fleet)) continue;
			any = true;
			if (!holdingPlanet(fleet, target) && !presentDuringFight(fleet, target)
					&& !returningAfterFight(fleet, target)) {
				return false;
			}
		}
		return any;
	}

	/**
	 * A finished fight drops {@link #presentDuringFight}. Fleets left outside the 400 hold
	 * still count while the return window is open and they remain in the target system.
	 * A fight can leave a fleet outside the 2000 fight band, including a fleet that
	 * counted as present only because it was near a fighting ally. The window is what
	 * lets that fleet burn back. Leaving the target system, or staying outside the hold
	 * after the window, fails the force.
	 */
	protected boolean returningAfterFight(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fightReturnOpen() || !fleetAlive(fleet) || target == null || target.getPrimaryEntity() == null) {
			return false;
		}
		return fleetInTargetSystem(fleet, target);
	}

	protected boolean fightReturnOpen() {
		if (fightReturnTimestamp == 0L) return false;
		return Global.getSector().getClock().getElapsedDaysSince(fightReturnTimestamp) < FIGHT_RETURN_DAYS;
	}

	/**
	 * Remember when a fight ends so the hold check does not fail on the first tick
	 * while the fleets are still coming back to the planet.
	 */
	protected void noteFightReturn(MarketAPI target) {
		if (forceInBattle()) {
			fightWasActive = true;
			fightReturnTimestamp = 0L;
			return;
		}
		if (fightWasActive) {
			fightWasActive = false;
			if (fightLeftFleetsOutsideHold(target)) {
				fightReturnTimestamp = Global.getSector().getClock().getTimestamp();
				AntebellumModPlugin.log.info("Antebellum: invasion fight ended at "
						+ (target != null ? target.getName() : targetId)
						+ "; the force has " + (int) FIGHT_RETURN_DAYS
						+ " days to return to the planet hold.");
			} else {
				fightReturnTimestamp = 0L;
			}
		}
		if (fightReturnTimestamp != 0L && forceOnTightHold(target)) {
			fightReturnTimestamp = 0L;
		}
	}

	/** True when a counted fleet is still in the target system but outside the tight hold. */
	protected boolean fightLeftFleetsOutsideHold(MarketAPI target) {
		if (target == null || target.getPrimaryEntity() == null) return false;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (catchingUp(fleet)) continue;
			if (holdingPlanet(fleet, target)) continue;
			if (fleetInTargetSystem(fleet, target)) return true;
		}
		return false;
	}

	/** The hold without the post-fight return allowance. */
	protected boolean forceOnTightHold(MarketAPI target) {
		boolean any = false;
		for (int i = 0; i < attackers.size(); i++) {
			CampaignFleetAPI fleet = attackers.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (catchingUp(fleet)) continue;
			any = true;
			if (!holdingPlanet(fleet, target) && !presentDuringFight(fleet, target)) return false;
		}
		return any;
	}

	/**
	 * A fleet in a fight near the planet, or moving to join that fight, still counts as present.
	 * Otherwise a fleet pulled out of hold range, or sent to join, would stall or fail the invasion.
	 */
	protected boolean presentDuringFight(CampaignFleetAPI fleet, MarketAPI target) {
		if (fightNearPlanet(fleet, target)) return true;
		CampaignFleetAPI fighting = fightingNearTarget(target);
		if (fighting == null || !fleetAlive(fleet) || target == null || target.getPrimaryEntity() == null) {
			return false;
		}
		SectorEntityToken planet = target.getPrimaryEntity();
		if (fleet.getContainingLocation() != planet.getContainingLocation()) return false;
		float nearPlanet = planet.getRadius() + fleet.getRadius() + FIGHT_HOLD_RANGE;
		if (Misc.getDistance(fleet, planet) <= nearPlanet) return true;
		float nearFight = FIGHT_HOLD_RANGE + fleet.getRadius() + fighting.getRadius();
		return Misc.getDistance(fleet, fighting) <= nearFight;
	}

	/** A fleet pulled into a fight near the planet still counts as present, so the hold does not fail. */
	protected boolean fightNearPlanet(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || fleet.getBattle() == null || target == null || target.getPrimaryEntity() == null) {
			return false;
		}
		SectorEntityToken planet = target.getPrimaryEntity();
		if (fleet.getContainingLocation() != planet.getContainingLocation()) return false;
		float reach = planet.getRadius() + fleet.getRadius() + FIGHT_HOLD_RANGE;
		return Misc.getDistance(fleet, planet) <= reach;
	}

	protected boolean inStationRange(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || !stationCanFight(target)) return false;
		CampaignFleetAPI station = Misc.getStationFleet(target);
		if (station == null || fleet.getContainingLocation() != station.getContainingLocation()) return false;
		float reach = station.getRadius() + fleet.getRadius();
		return Misc.getDistance(fleet, station) <= reach;
	}

	protected boolean inPlanetRange(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || target == null || target.getPrimaryEntity() == null) return false;
		SectorEntityToken planet = target.getPrimaryEntity();
		if (fleet.getContainingLocation() != planet.getContainingLocation()) return false;
		float reach = planet.getRadius() + fleet.getRadius();
		return Misc.getDistance(fleet, planet) <= reach;
	}

	protected boolean holdingPlanet(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet) || target == null || target.getPrimaryEntity() == null) return false;
		SectorEntityToken planet = target.getPrimaryEntity();
		if (fleet.getContainingLocation() != planet.getContainingLocation()) return false;
		float hold = planet.getRadius() + fleet.getRadius() + HOLD_MARGIN;
		return Misc.getDistance(fleet, planet) <= hold;
	}

	protected boolean fleetAlive(CampaignFleetAPI fleet) {
		return fleet != null && fleet.isAlive() && fleet.getContainingLocation() != null && !fleet.isDespawning();
	}

	protected void despawnAttackers() {
		for (int i = 0; i < attackers.size(); i++) despawnFleet(attackers.get(i));
		attackers.clear();
	}

	protected void despawnDefenders() {
		for (int i = 0; i < defenders.size(); i++) despawnFleet(defenders.get(i));
		defenders.clear();
	}

	/**
	 * After the invasion ends, leftover defenders stop the invasion-defense orders.
	 * Surviving fleets patrol like ordinary fleets instead of staying on "defending" assignments.
	 * The old landing order was overwritten on the next tick, which left small remnants
	 * still trying to defend after the attackers despawned.
	 */
	protected void standDownDefenders() {
		if (defendersReleased) {
			finishDefenderRelease();
			return;
		}
		MarketAPI target = findMarket(targetId);
		if (!marketPresent(target)) {
			defendersReleased = true;
			despawnDefenders();
			return;
		}
		defendersReleased = true;
		AntebellumModPlugin.log.info("Antebellum: " + logKind() + " released leftover defenders at "
				+ targetPlanetName() + " to normal patrols.");
		finishDefenderRelease();
	}

	protected void finishDefenderRelease() {
		MarketAPI target = findMarket(targetId);
		boolean anyLeft = false;
		for (int i = 0; i < defenders.size(); i++) {
			CampaignFleetAPI fleet = defenders.get(i);
			if (!fleetAlive(fleet)) {
				defenders.set(i, null);
				continue;
			}
			if (fleet.getBattle() != null) {
				anyLeft = true;
				continue;
			}
			releaseDefenderAsPatrol(fleet, target);
			defenders.set(i, null);
		}
		if (!anyLeft) defenders.clear();
	}

	protected void releaseDefenderAsPatrol(CampaignFleetAPI fleet, MarketAPI target) {
		if (!fleetAlive(fleet)) return;
		clearDefenderMissionFlags(fleet);
		if (fleet.getAI() instanceof ModularFleetAIAPI) {
			TacticalModulePlugin tactical = ((ModularFleetAIAPI) fleet.getAI()).getTacticalModule();
			if (tactical != null) {
				tactical.setTarget(null);
				tactical.forceTargetReEval();
			}
		}
		MarketAPI home = patrolHome(fleet, target);
		SectorEntityToken homeEntity = home != null ? home.getPrimaryEntity() : null;
		fleet.clearAssignments();
		clearPlanetOrbit(fleet);
		if (homeEntity == null) {
			fleet.setNoAutoDespawn(Boolean.FALSE);
			return;
		}
		String patrolText = "patrolling " + home.getName();
		if (fleet.getContainingLocation() != homeEntity.getContainingLocation()) {
			fleet.addAssignment(FleetAssignment.GO_TO_LOCATION, homeEntity, 1000f,
					"returning to " + home.getName());
		}
		fleet.addAssignment(FleetAssignment.PATROL_SYSTEM, homeEntity, 1000f, patrolText);
		fleet.setNoAutoDespawn(Boolean.FALSE);
	}

	protected void clearDefenderMissionFlags(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().unset(MEM_DEFENDER);
		fleet.getMemoryWithoutUpdate().unset(MEM_DEFENDER_MUSTER);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_WAR_FLEET);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_FIGHT_TO_THE_LAST);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_FLEET_DO_NOT_GET_SIDETRACKED);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_BUSY);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_SPECIAL_ACTION);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_NO_MILITARY_RESPONSE);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_NOT_CHASING_GHOST);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.DO_NOT_TRY_TO_AVOID_NEARBY_FLEETS);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_HOSTILE);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_LOW_REP_IMPACT);
	}

	protected MarketAPI patrolHome(CampaignFleetAPI fleet, MarketAPI target) {
		String musterId = null;
		if (fleet != null) {
			musterId = fleet.getMemoryWithoutUpdate().getString(MEM_DEFENDER_MUSTER);
		}
		MarketAPI muster = findMarket(musterId);
		if (ownedByDefenders(muster)) return muster;
		if (ownedByDefenders(target)) return target;
		if (muster != null && muster.getContainingLocation() != null) {
			MarketAPI local = defenderMarketIn(muster.getContainingLocation());
			if (local != null) return local;
		}
		if (target != null && target.getContainingLocation() != null) {
			MarketAPI local = defenderMarketIn(target.getContainingLocation());
			if (local != null) return local;
		}
		if (marketPresent(muster)) return muster;
		return target;
	}

	protected boolean ownedByDefenders(MarketAPI market) {
		return marketPresent(market) && defenderFactionId != null && defenderFactionId.equals(market.getFactionId());
	}

	protected MarketAPI defenderMarketIn(LocationAPI location) {
		if (location == null || defenderFactionId == null) return null;
		for (MarketAPI market : Global.getSector().getEconomy().getMarketsCopy()) {
			if (market == null || market.getContainingLocation() != location) continue;
			if (ownedByDefenders(market)) return market;
		}
		return null;
	}

	protected boolean anyDefenderAlive() {
		for (int i = 0; i < defenders.size(); i++) {
			if (fleetAlive(defenders.get(i))) return true;
		}
		return false;
	}

	protected void despawnFleet(CampaignFleetAPI fleet) {
		SAWFleetDespawn.fade(fleet);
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
