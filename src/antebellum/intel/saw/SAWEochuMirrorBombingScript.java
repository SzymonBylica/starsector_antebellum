package antebellum.intel.saw;

import java.util.List;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;

import antebellum.AntebellumModPlugin;

/**
 * Experimental coda for Eochu Bres saturation bombing.
 * After the 10-day saturation succeeds, the mirrors stay for {@link #DAYS} days
 * while the vanilla bombardment glow is replayed on them, then they are removed.
 * During those days the mirrors also close toward the planet, down to half the
 * planet diameter, so they look like they are falling.
 * Set {@link #ENABLED} to false to restore immediate mirror removal.
 * The rest of the bombing success path does not depend on this script.
 */
public class SAWEochuMirrorBombingScript implements EveryFrameScript {

	/** Flip to false, or delete this class and restore the immediate removal in applyEochu, to drop the experiment. */
	public static final boolean ENABLED = true;
	public static final float DAYS = 3f;
	public static final String MEM_START = "$ante_saw_eochuMirrorBombingStart";
	public static final String MEM_DONE = "$ante_saw_eochuMirrorBombingDone";
	public static final String MEM_RADIUS_PREFIX = "$ante_saw_eochuMirrorRadius_";

	protected boolean done;

	/**
	 * Starts the mirror bombardment if any mirrors remain.
	 * Falls back to immediate removal when the experiment is off or no mirrors are found.
	 */
	public static String beginAfterBombing(MarketAPI market) {
		if (!ENABLED) {
			return SAWStrategicBombingEffects.removePhysicalMirrors(market);
		}
		List<SectorEntityToken> mirrors = SAWStrategicBombingEffects.findPhysicalMirrors(market);
		if (mirrors.isEmpty()) {
			markDone();
			SAWStrategicBombingEffects.applyColdIfMirrorsGone(market);
			return "found no stellar-mirror entities orbiting the planet.";
		}
		MemoryAPI mem = memory();
		if (mem != null) {
			mem.unset(MEM_DONE);
			if (!mem.contains(MEM_START)) {
				mem.set(MEM_START, Long.valueOf(Global.getSector().getClock().getTimestamp()));
			}
		}
		rememberStartRadii(market, mirrors);
		ensure();
		return "started experimental " + (int) DAYS + "-day bombardment of stellar-mirror entities "
				+ describe(mirrors) + ", closing toward the planet.";
	}

	/** Restarts the coda after a load, or finishes leftover mirrors if the timer already ran out. */
	public static void ensure() {
		if (Global.getSector() == null) return;
		MemoryAPI mem = memory();
		if (mem == null) return;
		if (!ENABLED) {
			if (mem.contains(MEM_START) && !mem.getBoolean(MEM_DONE)) {
				finishNow("experiment disabled");
			}
			return;
		}
		if (mem.getBoolean(MEM_DONE)) {
			removeLeftoverMirrors();
			SAWStrategicBombingEffects.applyColdIfMirrorsGone();
			return;
		}
		if (!mem.contains(MEM_START)) {
			SAWStrategicBombingEffects.applyColdIfMirrorsGone();
			return;
		}
		if (elapsedDays() >= DAYS) {
			finishNow("timer already finished");
			return;
		}
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWEochuMirrorBombingScript && !script.isDone()) return;
		}
		Global.getSector().addScript(new SAWEochuMirrorBombingScript());
	}

	public static void clear() {
		MemoryAPI mem = memory();
		if (mem == null) return;
		mem.unset(MEM_START);
		mem.unset(MEM_DONE);
		clearStartRadii(mem);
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
		if (!ENABLED) {
			finishNow("experiment disabled");
			return;
		}
		MarketAPI market = SAWStrategicBombingEffects.findMarket(SAWStrategicBombingEffects.MARKET_EOCHU);
		List<SectorEntityToken> mirrors = SAWStrategicBombingEffects.findPhysicalMirrors(market);
		if (mirrors.isEmpty()) {
			markDone();
			SAWStrategicBombingEffects.applyColdIfMirrorsGone(market);
			done = true;
			return;
		}
		if (elapsedDays() >= DAYS) {
			finishNow("mirror bombardment finished");
			return;
		}
		closeMirrorsTowardPlanet(market, mirrors);
		for (int i = 0; i < mirrors.size(); i++) {
			keepBombardmentVisual(mirrors.get(i));
		}
	}

	protected static void finishNow(String reason) {
		MarketAPI market = SAWStrategicBombingEffects.findMarket(SAWStrategicBombingEffects.MARKET_EOCHU);
		String removed = SAWStrategicBombingEffects.removePhysicalMirrors(market);
		markDone();
		boolean addedCold = SAWStrategicBombingEffects.applyColdIfMirrorsGone(market);
		AntebellumModPlugin.log.info("Antebellum: experimental Eochu Bres mirror bombardment ended ("
				+ reason + "); " + removed
				+ (addedCold ? " Added the cold condition." : ""));
		if (Global.getSector() != null) {
			for (EveryFrameScript script : Global.getSector().getScripts()) {
				if (script instanceof SAWEochuMirrorBombingScript) {
					((SAWEochuMirrorBombingScript) script).done = true;
				}
			}
		}
	}

	protected static void removeLeftoverMirrors() {
		MarketAPI market = SAWStrategicBombingEffects.findMarket(SAWStrategicBombingEffects.MARKET_EOCHU);
		List<SectorEntityToken> mirrors = SAWStrategicBombingEffects.findPhysicalMirrors(market);
		if (!mirrors.isEmpty()) {
			SAWStrategicBombingEffects.removePhysicalMirrors(market);
		}
		SAWStrategicBombingEffects.applyColdIfMirrorsGone(market);
	}

	/**
	 * Shrinks each mirror orbit from its stored start radius to half the planet
	 * diameter. Public orbit setters are enough: radius is not writable on {@code OrbitAPI}.
	 */
	protected static void closeMirrorsTowardPlanet(MarketAPI market, List<SectorEntityToken> mirrors) {
		if (market == null || mirrors == null || mirrors.isEmpty()) return;
		SectorEntityToken planet = market.getPrimaryEntity();
		if (planet == null || planet.getRadius() <= 0f) return;
		rememberStartRadii(market, mirrors);
		float target = planet.getRadius();
		float progress = elapsedDays() / DAYS;
		if (progress < 0f) progress = 0f;
		if (progress > 1f) progress = 1f;
		MemoryAPI mem = memory();
		for (int i = 0; i < mirrors.size(); i++) {
			SectorEntityToken mirror = mirrors.get(i);
			if (mirror == null) continue;
			float start = startRadius(mem, mirror, planet);
			if (start <= target) continue;
			float radius = start + (target - start) * progress;
			float period = mirror.getCircularOrbitPeriod();
			if (period == 0f) continue;
			SectorEntityToken focus = mirror.getOrbitFocus();
			if (focus == null) focus = planet;
			mirror.setCircularOrbitPointingDown(focus, mirror.getCircularOrbitAngle(), radius, period);
		}
	}

	protected static void rememberStartRadii(MarketAPI market, List<SectorEntityToken> mirrors) {
		MemoryAPI mem = memory();
		if (mem == null || market == null || mirrors == null) return;
		SectorEntityToken planet = market.getPrimaryEntity();
		for (int i = 0; i < mirrors.size(); i++) {
			SectorEntityToken mirror = mirrors.get(i);
			if (mirror == null) continue;
			String key = radiusKey(mirror);
			if (key == null || mem.contains(key)) continue;
			mem.set(key, Float.valueOf(currentRadius(mirror, planet)));
		}
	}

	protected static float startRadius(MemoryAPI mem, SectorEntityToken mirror, SectorEntityToken planet) {
		String key = radiusKey(mirror);
		if (mem != null && key != null && mem.contains(key)) {
			return mem.getFloat(key);
		}
		return currentRadius(mirror, planet);
	}

	protected static float currentRadius(SectorEntityToken mirror, SectorEntityToken planet) {
		if (mirror == null) return 0f;
		float radius = mirror.getCircularOrbitRadius();
		if (radius > 0f) return radius;
		if (planet == null || planet.getLocation() == null || mirror.getLocation() == null) return 0f;
		float dx = mirror.getLocation().x - planet.getLocation().x;
		float dy = mirror.getLocation().y - planet.getLocation().y;
		return (float) Math.sqrt(dx * dx + dy * dy);
	}

	protected static String radiusKey(SectorEntityToken mirror) {
		if (mirror == null) return null;
		if (mirror.getId() != null) return MEM_RADIUS_PREFIX + mirror.getId();
		if (mirror.getName() != null) return MEM_RADIUS_PREFIX + mirror.getName();
		return null;
	}

	protected static void clearStartRadii(MemoryAPI mem) {
		if (mem == null) return;
		for (int i = 0; i < SAWStrategicBombingEffects.EOCHU_MIRROR_IDS.length; i++) {
			mem.unset(MEM_RADIUS_PREFIX + SAWStrategicBombingEffects.EOCHU_MIRROR_IDS[i]);
		}
	}

	/**
	 * Same glow the planet saturation uses. {@link MarketCMD#addBombardVisual} plays only
	 * while the entity is in the player's current location, and a zero radius would divide by zero.
	 */
	protected static void keepBombardmentVisual(SectorEntityToken mirror) {
		if (mirror == null || mirror.getRadius() <= 0f) return;
		if (bombardmentVisualRunning(mirror)) return;
		MarketCMD.addBombardVisual(mirror);
	}

	protected static boolean bombardmentVisualRunning(SectorEntityToken mirror) {
		if (mirror == null || mirror.getScripts() == null) return false;
		for (EveryFrameScript script : mirror.getScripts()) {
			if (script instanceof MarketCMD.BombardmentAnimation && !script.isDone()) return true;
		}
		return false;
	}

	protected static float elapsedDays() {
		MemoryAPI mem = memory();
		if (mem == null || !mem.contains(MEM_START) || Global.getSector().getClock() == null) return 0f;
		return Global.getSector().getClock().getElapsedDaysSince(mem.getLong(MEM_START));
	}

	protected static void markDone() {
		MemoryAPI mem = memory();
		if (mem == null) return;
		mem.set(MEM_DONE, true);
		mem.unset(MEM_START);
		clearStartRadii(mem);
	}

	protected static MemoryAPI memory() {
		if (Global.getSector() == null) return null;
		return Global.getSector().getMemoryWithoutUpdate();
	}

	protected static String describe(List<SectorEntityToken> mirrors) {
		StringBuilder ids = new StringBuilder();
		for (int i = 0; i < mirrors.size(); i++) {
			SectorEntityToken mirror = mirrors.get(i);
			if (i > 0) ids.append(", ");
			ids.append(mirror.getId() != null ? mirror.getId() : mirror.getName());
		}
		return ids.toString();
	}
}
