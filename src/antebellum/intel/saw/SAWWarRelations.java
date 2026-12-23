package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.RepLevel;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.intel.FactionHostilityIntel;
import com.fs.starfarer.api.impl.campaign.intel.FactionHostilityManager;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;

import antebellum.AnteIds;
import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War runs, locks faction relations: Hegemony vs Tri-Tachyon stay at war (vanilla
 * {@link FactionHostilityManager} / {@link FactionHostilityIntel}, same as sector start and SD crisis exclusions),
 * and the Persean League, Luddic Church, and Sindrian Diktat (when it exists) stay neutral with each other and with both
 * belligerents. Pre-war values are saved and restored when the crisis ends.
 */
public class SAWWarRelations {

	public static final String MEM_REL_BACKUP = "$ante_saw_relBackup";
	public static final String MEM_ENFORCER = "$ante_saw_relEnforcer";
	/** Pairs we are overriding; used to restore exactly on war end. */
	public static final String MEM_MANAGED_PAIRS = "$ante_saw_relManagedPairs";
	public static final String MEM_USING_HOSTILITY_INTEL = "$ante_saw_hegTtHostilityIntel";

	private static final float ENFORCE_INTERVAL_DAYS = 1f;

	private SAWWarRelations() {
	}

	/** Diktat is managed only when it owns at least one market (not true on Antebellum c178). */
	public static boolean isDiktatInPlay() {
		FactionAPI diktat = Global.getSector().getFaction(Factions.DIKTAT);
		if (diktat == null) return false;
		return !Misc.getFactionMarkets(diktat).isEmpty();
	}

	public static void apply() {
		SectorAPI sector = Global.getSector();
		MemoryAPI mem = sector.getMemoryWithoutUpdate();
		ensureFactionHostilityManager(sector);

		List<String[]> pairs = buildManagedPairs();
		Map<String, Float> backup = new LinkedHashMap<>();
		List<String> pairKeys = new ArrayList<>();
		for (String[] pair : pairs) {
			String key = pairKey(pair[0], pair[1]);
			pairKeys.add(key);
			FactionAPI a = sector.getFaction(pair[0]);
			FactionAPI b = sector.getFaction(pair[1]);
			if (a == null || b == null) {
				AntebellumModPlugin.log.warn("Antebellum: missing faction for war relation lock " + key);
				continue;
			}
			backup.put(key, a.getRelationship(b.getId()));
		}
		mem.set(MEM_REL_BACKUP, backup);
		mem.set(MEM_MANAGED_PAIRS, pairKeys);

		keepCharteryNotHostileToTriTachyon();

		for (String factionId : getExcludedFactionIds()) {
			FactionHostilityManager.getInstance().setExcluded(factionId, true);
		}

		for (String excludeId : getExcludedFactionIds()) {
			FactionAPI faction = sector.getFaction(excludeId);
			if (faction == null) continue;
			for (FactionHostilityIntel intel : FactionHostilityManager.getInstance().getHostilitiesInvolving(faction)) {
				if (intel.isEnded() || intel.isEnding()) continue;
				intel.endHostilties();
			}
		}

		FactionAPI heg = sector.getFaction(Factions.HEGEMONY);
		FactionAPI tt = sector.getFaction(Factions.TRITACHYON);
		if (heg != null && tt != null) {
			FactionHostilityManager.getInstance().startHostilities(heg, tt);
			mem.set(MEM_USING_HOSTILITY_INTEL, true);
		}

		enforceLocks();

		if (mem.get(MEM_ENFORCER) == null) {
			SAWWarRelationsEnforcer enforcer = new SAWWarRelationsEnforcer();
			sector.addScript(enforcer);
			mem.set(MEM_ENFORCER, enforcer);
		}

		if (!isDiktatInPlay()) {
			AntebellumModPlugin.log.info("Antebellum: Second AI War relation lock skips Diktat (not in play in this save)");
		}
	}

	public static void clear() {
		SectorAPI sector = Global.getSector();
		MemoryAPI mem = sector.getMemoryWithoutUpdate();

		Object enforcer = mem.get(MEM_ENFORCER);
		if (enforcer instanceof EveryFrameScript) {
			sector.removeScript((EveryFrameScript) enforcer);
		}
		mem.unset(MEM_ENFORCER);

		restoreFromBackup();

		FactionAPI heg = sector.getFaction(Factions.HEGEMONY);
		FactionAPI tt = sector.getFaction(Factions.TRITACHYON);
		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager != null && heg != null && tt != null) {
			FactionHostilityIntel intel = manager.getHostilties(heg, tt);
			if (intel != null && !intel.isEnded()) {
				intel.endImmediately();
			}
		}
		mem.unset(MEM_USING_HOSTILITY_INTEL);

		if (manager != null) {
			for (String factionId : getExcludedFactionIds()) {
				manager.setExcluded(factionId, false);
			}
		}

		mem.unset(MEM_REL_BACKUP);
		mem.unset(MEM_MANAGED_PAIRS);
	}

	@SuppressWarnings("unchecked")
	protected static void restoreFromBackup() {
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		Object raw = mem.get(MEM_REL_BACKUP);
		if (!(raw instanceof Map)) return;
		Map<String, Float> backup = (Map<String, Float>) raw;
		SectorAPI sector = Global.getSector();
		for (Map.Entry<String, Float> e : backup.entrySet()) {
			String[] ids = parsePairKey(e.getKey());
			if (ids == null) continue;
			FactionAPI a = sector.getFaction(ids[0]);
			if (a == null) continue;
			a.setRelationship(ids[1], e.getValue());
		}
	}

	protected static void enforceLocks() {
		SectorAPI sector = Global.getSector();
		FactionAPI heg = sector.getFaction(Factions.HEGEMONY);
		FactionAPI tt = sector.getFaction(Factions.TRITACHYON);
		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager != null && heg != null && tt != null && !manager.areHostilitiesOngoing(heg, tt)) {
			manager.startHostilities(heg, tt);
		}
		if (heg != null && tt != null && !heg.isHostileTo(tt)) {
			heg.setRelationship(tt.getId(), RepLevel.HOSTILE);
		}

		keepCharteryNotHostileToTriTachyon();

		for (String[] pair : buildNeutralPairs()) {
			FactionAPI a = sector.getFaction(pair[0]);
			FactionAPI b = sector.getFaction(pair[1]);
			if (a == null || b == null) continue;
			if (a.getRelationshipLevel(b.getId()) != RepLevel.NEUTRAL) {
				a.setRelationship(b.getId(), RepLevel.NEUTRAL);
			}
		}
	}

	/**
	 * Re-apply war locks after a save is loaded. A war that started before the Chartery lock
	 * still has the pre-war backup, so the Chartery pair is added before the relation is changed.
	 */
	public static void ensureForActiveWar() {
		if (!SecondAIWar.isActive()) return;
		SectorAPI sector = Global.getSector();
		MemoryAPI mem = sector.getMemoryWithoutUpdate();
		ensureFactionHostilityManager(sector);
		rememberCharteryPairIfMissing();
		enforceLocks();
		if (mem.get(MEM_ENFORCER) == null) {
			SAWWarRelationsEnforcer enforcer = new SAWWarRelationsEnforcer();
			sector.addScript(enforcer);
			mem.set(MEM_ENFORCER, enforcer);
		}
	}

	/**
	 * The Chartery is not a belligerent. Vanilla random hostilities can make it hostile to
	 * Tri-Tachyon, including before the war starts. During the war that pair stays non-hostile.
	 * Other Chartery hostilities are left alone.
	 */
	protected static void keepCharteryNotHostileToTriTachyon() {
		SectorAPI sector = Global.getSector();
		FactionAPI chartery = sector.getFaction(AnteIds.CHARTERY);
		FactionAPI tt = sector.getFaction(Factions.TRITACHYON);
		if (chartery == null || tt == null) return;

		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager != null) {
			FactionHostilityIntel intel = manager.getHostilties(chartery, tt);
			if (intel != null && !intel.isEnded() && !intel.isEnding()) {
				intel.endHostilties();
			}
		}
		if (chartery.isHostileTo(tt)) {
			chartery.setRelationship(tt.getId(), RepLevel.NEUTRAL);
		}
	}

	@SuppressWarnings("unchecked")
	protected static void rememberCharteryPairIfMissing() {
		SectorAPI sector = Global.getSector();
		FactionAPI chartery = sector.getFaction(AnteIds.CHARTERY);
		FactionAPI tt = sector.getFaction(Factions.TRITACHYON);
		if (chartery == null || tt == null) return;

		MemoryAPI mem = sector.getMemoryWithoutUpdate();
		String key = pairKey(AnteIds.CHARTERY, Factions.TRITACHYON);
		Object rawBackup = mem.get(MEM_REL_BACKUP);
		if (rawBackup instanceof Map) {
			Map<String, Float> backup = (Map<String, Float>) rawBackup;
			if (!backup.containsKey(key)) {
				backup.put(key, chartery.getRelationship(tt.getId()));
			}
		}
		Object rawPairs = mem.get(MEM_MANAGED_PAIRS);
		if (rawPairs instanceof List) {
			List<String> pairKeys = (List<String>) rawPairs;
			if (!pairKeys.contains(key)) pairKeys.add(key);
		}
	}

	protected static List<String[]> buildManagedPairs() {
		List<String[]> pairs = new ArrayList<>();
		pairs.add(pair(Factions.HEGEMONY, Factions.TRITACHYON));
		pairs.add(pair(AnteIds.CHARTERY, Factions.TRITACHYON));
		for (String[] p : buildNeutralPairs()) {
			pairs.add(p);
		}
		return pairs;
	}

	protected static List<String[]> buildNeutralPairs() {
		List<String[]> pairs = new ArrayList<>();
		String[] neutralFactions = neutralFactionIds();
		for (int i = 0; i < neutralFactions.length; i++) {
			for (int j = i + 1; j < neutralFactions.length; j++) {
				pairs.add(pair(neutralFactions[i], neutralFactions[j]));
			}
		}
		for (String neutral : neutralFactions) {
			pairs.add(pair(neutral, Factions.HEGEMONY));
			pairs.add(pair(neutral, Factions.TRITACHYON));
		}
		return pairs;
	}

	protected static String[] neutralFactionIds() {
		if (isDiktatInPlay()) {
			return new String[] {Factions.PERSEAN, Factions.LUDDIC_CHURCH, Factions.DIKTAT};
		}
		return new String[] {Factions.PERSEAN, Factions.LUDDIC_CHURCH};
	}

	protected static Set<String> getExcludedFactionIds() {
		Set<String> ids = new LinkedHashSet<>();
		ids.add(Factions.PERSEAN);
		ids.add(Factions.LUDDIC_CHURCH);
		if (isDiktatInPlay()) {
			ids.add(Factions.DIKTAT);
		}
		return ids;
	}

	protected static void ensureFactionHostilityManager(SectorAPI sector) {
		if (!sector.hasScript(FactionHostilityManager.class)) {
			sector.addScript(new FactionHostilityManager());
		}
	}

	protected static String[] pair(String a, String b) {
		return new String[] {a, b};
	}

	public static String pairKey(String a, String b) {
		if (a.compareTo(b) < 0) {
			return a + "|" + b;
		}
		return b + "|" + a;
	}

	protected static String[] parsePairKey(String key) {
		int idx = key.indexOf('|');
		if (idx <= 0 || idx >= key.length() - 1) return null;
		return new String[] {key.substring(0, idx), key.substring(idx + 1)};
	}

	public static class SAWWarRelationsEnforcer implements EveryFrameScript {

		protected IntervalUtil interval = new IntervalUtil(ENFORCE_INTERVAL_DAYS, ENFORCE_INTERVAL_DAYS);

		@Override
		public boolean isDone() {
			return !SecondAIWar.isActive();
		}

		@Override
		public boolean runWhilePaused() {
			return false;
		}

		@Override
		public void advance(float amount) {
			if (!SecondAIWar.isActive()) {
				return;
			}
			float days = Global.getSector().getClock().convertToDays(amount);
			interval.advance(days);
			if (interval.intervalElapsed()) {
				enforceLocks();
			}
		}
	}
}