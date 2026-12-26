package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONObject;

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
 * While the Second AI War runs, vanilla random hostility starts and ends are suppressed.
 * Hegemony and Tri-Tachyon stay at war. The Persean League, Luddic Church, and Sindrian Diktat
 * (when it owns a market) stay out of new random wars and stay neutral with each other and with
 * both belligerents. Pre-war relations and hostility-manager exclusions are saved and restored
 * when the crisis ends, so vanilla random hostilities can start again.
 * The wartime relations and hostility suppression are applied once when the war starts,
 * and again about once a day as a sanity check.
 */
public class SAWWarRelations {

	public static final String MEM_REL_BACKUP = "$ante_saw_relBackup";
	public static final String MEM_ENFORCER = "$ante_saw_relEnforcer";
	/** Pairs we are overriding; used to restore exactly on war end. */
	public static final String MEM_MANAGED_PAIRS = "$ante_saw_relManagedPairs";
	public static final String MEM_USING_HOSTILITY_INTEL = "$ante_saw_hegTtHostilityIntel";
	/** Faction id to whether that faction was already excluded before the war. */
	public static final String MEM_EXCLUDE_BACKUP = "$ante_saw_hostilityExcludeBackup";
	/** Faction-pair relations after the wartime lock, used if a leftover hostility intel ends. */
	public static final String MEM_WARTIME_REL = "$ante_saw_wartimeRel";
	/** Sanity-check interval while the war runs. Relations stay put, so this is not a per-frame lock. */
	public static final float ENFORCE_INTERVAL_DAYS = 1f;

	private SAWWarRelations() {
	}

	/** Diktat is managed only when it owns at least one market (not true on the Cycle 179 Antebellum start). */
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
		Map<String, Float> backup = new LinkedHashMap<String, Float>();
		List<String> pairKeys = new ArrayList<String>();
		for (String[] pair : pairs) {
			String key = pairKey(pair[0], pair[1]);
			pairKeys.add(key);
			FactionAPI a = sector.getFaction(pair[0]);
			FactionAPI b = sector.getFaction(pair[1]);
			if (a == null || b == null) {
				AntebellumModPlugin.log.warn("Antebellum: missing faction for war relation lock " + key);
				continue;
			}
			backup.put(key, Float.valueOf(a.getRelationship(b.getId())));
		}
		mem.set(MEM_REL_BACKUP, backup);
		mem.set(MEM_MANAGED_PAIRS, pairKeys);

		rememberExclusionBackup();
		applyWartimePolicy();
		if (Global.getSector().getFaction(Factions.HEGEMONY) != null
				&& Global.getSector().getFaction(Factions.TRITACHYON) != null) {
			mem.set(MEM_USING_HOSTILITY_INTEL, true);
		}

		applyWartimeRelations();
		rememberWartimeRelations();

		if (mem.get(MEM_ENFORCER) == null) {
			SAWWarRelationsEnforcer enforcer = new SAWWarRelationsEnforcer();
			sector.addScript(enforcer);
			mem.set(MEM_ENFORCER, enforcer);
		}

		if (!isDiktatInPlay()) {
			AntebellumModPlugin.log.info("Antebellum: Second AI War relation lock skips Diktat (not in play in this save)");
		}
		AntebellumModPlugin.log.info("Antebellum: vanilla random hostility starts and ends are suppressed for the Second AI War");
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

		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager != null) {
			List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(manager.getActive());
			for (int i = 0; i < copy.size(); i++) {
				EveryFrameScript script = copy.get(i);
				if (!(script instanceof FactionHostilityIntel)) continue;
				FactionHostilityIntel intel = (FactionHostilityIntel) script;
				if (!isWarHostility(intel) || intel.isEnded()) continue;
				intel.endImmediately();
			}
		}
		mem.unset(MEM_USING_HOSTILITY_INTEL);

		restoreExclusions();

		mem.unset(MEM_REL_BACKUP);
		mem.unset(MEM_MANAGED_PAIRS);
		mem.unset(MEM_EXCLUDE_BACKUP);
		mem.unset(MEM_WARTIME_REL);
		AntebellumModPlugin.log.info("Antebellum: vanilla random hostility events restored after the Second AI War");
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
			a.setRelationship(ids[1], e.getValue().floatValue());
		}
	}

	/**
	 * Reapply the wartime relation lock and hostility suppression. Used once at war start
	 * and about once a day while the war runs. New random wars cannot start while the
	 * engaging factions stay excluded. A leftover intel that is not the Hegemony and
	 * Tri-Tachyon war is closed immediately, then the wartime relation for that pair is
	 * written back. Hostilities for that war are started only when no intel for the pair
	 * is still listed, including one that is ending.
	 */
	protected static void applyWartimePolicy() {
		applyHostilitySuppression();
		endUnwantedHostilityIntels();
		if (SAWCeasefire.isActive()) {
			applyCeasefireRelations();
			keepCharteryNotHostileToTriTachyon();
			return;
		}
		applyWartimeRelations();
		keepCharteryNotHostileToTriTachyon();
		keepWarHostilities();
	}

	/**
	 * Ceasefire: Hegemony and Tri-Tachyon are not at war, but stay inhospitable.
	 * The hostility intel for that pair is closed without ending the crisis.
	 */
	public static void applyCeasefireRelations() {
		endWarHostilitiesQuietly();
		SectorAPI sector = Global.getSector();
		FactionAPI heg = sector.getFaction(Factions.HEGEMONY);
		FactionAPI tt = sector.getFaction(Factions.TRITACHYON);
		if (heg != null && tt != null) {
			heg.setRelationship(tt.getId(), RepLevel.INHOSPITABLE);
		}
		for (String[] pair : buildNeutralPairs()) {
			FactionAPI a = sector.getFaction(pair[0]);
			FactionAPI b = sector.getFaction(pair[1]);
			if (a == null || b == null) continue;
			a.setRelationship(b.getId(), RepLevel.NEUTRAL);
		}
	}

	/** After the ceasefire, put Hegemony and Tri-Tachyon back at war. */
	public static void restoreWartimeHostilities() {
		if (!SecondAIWar.isActive()) return;
		applyWartimeRelations();
		keepCharteryNotHostileToTriTachyon();
		keepWarHostilities();
	}

	protected static void endWarHostilitiesQuietly() {
		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager == null) return;
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(manager.getActive());
		for (int i = 0; i < copy.size(); i++) {
			EveryFrameScript script = copy.get(i);
			if (!(script instanceof FactionHostilityIntel)) continue;
			FactionHostilityIntel intel = (FactionHostilityIntel) script;
			if (!isWarHostility(intel)) continue;
			if (!intel.isEnded() && !intel.isEnding()) {
				intel.endImmediately();
			}
		}
	}

	protected static void applyHostilitySuppression() {
		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager == null) return;
		for (String factionId : getSuppressedFactionIds()) {
			manager.setExcluded(factionId, true);
		}
	}

	protected static void keepWarHostilities() {
		SectorAPI sector = Global.getSector();
		FactionAPI heg = sector.getFaction(Factions.HEGEMONY);
		FactionAPI tt = sector.getFaction(Factions.TRITACHYON);
		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager != null && heg != null && tt != null) {
			collapseDuplicateWarHostilities(manager);
			// getHostilties returns the first intel with this conflict id, including one that
			// is ending. areHostilitiesOngoing is then false, but startHostilities still adds
			// another intel. Starting only when getHostilties is null stops that loop.
			if (manager.getHostilties(heg, tt) == null) {
				manager.startHostilities(heg, tt);
			}
		}
		if (heg != null && tt != null && !heg.isHostileTo(tt)) {
			heg.setRelationship(tt.getId(), RepLevel.HOSTILE);
		}
	}

	/**
	 * A loaded save from the old restart loop can hold several Hegemony and Tri-Tachyon
	 * hostility intels. Keep one that is still ongoing and close the extras without posting
	 * another start or end notice.
	 */
	protected static void collapseDuplicateWarHostilities(FactionHostilityManager manager) {
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(manager.getActive());
		FactionHostilityIntel keep = null;
		for (int i = 0; i < copy.size(); i++) {
			EveryFrameScript script = copy.get(i);
			if (!(script instanceof FactionHostilityIntel)) continue;
			FactionHostilityIntel intel = (FactionHostilityIntel) script;
			if (!isWarHostility(intel)) continue;
			if (intel.isEnded() || intel.isEnding()) continue;
			if (keep == null) {
				keep = intel;
			} else {
				intel.endImmediately();
			}
		}
	}

	protected static void endUnwantedHostilityIntels() {
		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager == null) return;
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(manager.getActive());
		for (int i = 0; i < copy.size(); i++) {
			EveryFrameScript script = copy.get(i);
			if (!(script instanceof FactionHostilityIntel)) continue;
			FactionHostilityIntel intel = (FactionHostilityIntel) script;
			if (isWarHostility(intel)) continue;
			if (!intel.isEnded() && !intel.isEnding()) {
				// endImmediately closes the intel without the Hostilities Ended notice.
				// endHostilties would post that notice and leave the intel listed for three days.
				intel.endImmediately();
			}
			restoreWartimePair(intel.getOne(), intel.getTwo());
		}
	}

	protected static boolean isWarHostility(FactionHostilityIntel intel) {
		if (intel == null || intel.getOne() == null || intel.getTwo() == null) return false;
		String a = intel.getOne().getId();
		String b = intel.getTwo().getId();
		return (Factions.HEGEMONY.equals(a) && Factions.TRITACHYON.equals(b))
				|| (Factions.TRITACHYON.equals(a) && Factions.HEGEMONY.equals(b));
	}

	protected static void applyWartimeRelations() {
		SectorAPI sector = Global.getSector();
		FactionAPI heg = sector.getFaction(Factions.HEGEMONY);
		FactionAPI tt = sector.getFaction(Factions.TRITACHYON);
		if (heg != null && tt != null) {
			heg.setRelationship(tt.getId(), RepLevel.HOSTILE);
		}
		for (String[] pair : buildNeutralPairs()) {
			FactionAPI a = sector.getFaction(pair[0]);
			FactionAPI b = sector.getFaction(pair[1]);
			if (a == null || b == null) continue;
			a.setRelationship(b.getId(), RepLevel.NEUTRAL);
		}
	}

	@SuppressWarnings("unchecked")
	protected static void rememberWartimeRelations() {
		SectorAPI sector = Global.getSector();
		Map<String, Float> wartime = new LinkedHashMap<String, Float>();
		List<FactionAPI> factions = sector.getAllFactions();
		for (int i = 0; i < factions.size(); i++) {
			FactionAPI a = factions.get(i);
			if (a == null || a.isPlayerFaction()) continue;
			for (int j = i + 1; j < factions.size(); j++) {
				FactionAPI b = factions.get(j);
				if (b == null || b.isPlayerFaction()) continue;
				wartime.put(pairKey(a.getId(), b.getId()), Float.valueOf(a.getRelationship(b.getId())));
			}
		}
		Global.getSector().getMemoryWithoutUpdate().set(MEM_WARTIME_REL, wartime);
	}

	@SuppressWarnings("unchecked")
	protected static void restoreWartimePair(FactionAPI a, FactionAPI b) {
		if (a == null || b == null) return;
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		Object raw = mem.get(MEM_WARTIME_REL);
		if (raw instanceof Map) {
			Map<String, Float> wartime = (Map<String, Float>) raw;
			Float value = wartime.get(pairKey(a.getId(), b.getId()));
			if (value != null) {
				a.setRelationship(b.getId(), value.floatValue());
				return;
			}
		}
		if (isNeutralManagedPair(a.getId(), b.getId())) {
			a.setRelationship(b.getId(), RepLevel.NEUTRAL);
		}
	}

	protected static boolean isNeutralManagedPair(String a, String b) {
		for (String[] pair : buildNeutralPairs()) {
			if ((pair[0].equals(a) && pair[1].equals(b)) || (pair[0].equals(b) && pair[1].equals(a))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Re-apply war locks after a save is loaded. A war that started before this suppression
	 * still has the pre-war relation backup, so exclusions and leftover intels are brought
	 * onto the current wartime policy without rewriting that backup.
	 */
	public static void ensureForActiveWar() {
		if (!SecondAIWar.isActive()) return;
		SectorAPI sector = Global.getSector();
		MemoryAPI mem = sector.getMemoryWithoutUpdate();
		ensureFactionHostilityManager(sector);
		rememberCharteryPairIfMissing();
		if (mem.get(MEM_EXCLUDE_BACKUP) == null) {
			rememberExclusionBackupForLoadedWar();
		}
		if (mem.get(MEM_WARTIME_REL) == null) {
			applyWartimeRelations();
			keepCharteryNotHostileToTriTachyon();
			keepWarHostilities();
			rememberWartimeRelations();
		}
		applyWartimePolicy();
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
				intel.endImmediately();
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
				backup.put(key, Float.valueOf(chartery.getRelationship(tt.getId())));
			}
		}
		Object rawPairs = mem.get(MEM_MANAGED_PAIRS);
		if (rawPairs instanceof List) {
			List<String> pairKeys = (List<String>) rawPairs;
			if (!pairKeys.contains(key)) pairKeys.add(key);
		}
	}

	protected static void rememberExclusionBackup() {
		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager == null) return;
		Map<String, Boolean> backup = new LinkedHashMap<String, Boolean>();
		for (String factionId : getSuppressedFactionIds()) {
			backup.put(factionId, Boolean.valueOf(manager.isExcluded(factionId)));
		}
		Global.getSector().getMemoryWithoutUpdate().set(MEM_EXCLUDE_BACKUP, backup);
	}

	/**
	 * An older war save already excluded the League, Church, and Diktat. Those three were
	 * not excluded before that war. Other factions keep whatever exclusion they have now.
	 */
	protected static void rememberExclusionBackupForLoadedWar() {
		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager == null) return;
		Set<String> previouslyLocked = getExcludedFactionIds();
		Map<String, Boolean> backup = new LinkedHashMap<String, Boolean>();
		for (String factionId : getSuppressedFactionIds()) {
			boolean wasExcluded = previouslyLocked.contains(factionId) ? false : manager.isExcluded(factionId);
			backup.put(factionId, Boolean.valueOf(wasExcluded));
		}
		Global.getSector().getMemoryWithoutUpdate().set(MEM_EXCLUDE_BACKUP, backup);
	}

	@SuppressWarnings("unchecked")
	protected static void restoreExclusions() {
		FactionHostilityManager manager = FactionHostilityManager.getInstance();
		if (manager == null) return;
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		Object raw = mem.get(MEM_EXCLUDE_BACKUP);
		if (raw instanceof Map) {
			Map<String, Boolean> backup = (Map<String, Boolean>) raw;
			for (Map.Entry<String, Boolean> e : backup.entrySet()) {
				manager.setExcluded(e.getKey(), e.getValue() != null && e.getValue().booleanValue());
			}
			return;
		}
		for (String factionId : getExcludedFactionIds()) {
			manager.setExcluded(factionId, false);
		}
		for (String factionId : getSuppressedFactionIds()) {
			if (getExcludedFactionIds().contains(factionId)) continue;
			manager.setExcluded(factionId, false);
		}
	}

	protected static List<String[]> buildManagedPairs() {
		List<String[]> pairs = new ArrayList<String[]>();
		pairs.add(pair(Factions.HEGEMONY, Factions.TRITACHYON));
		pairs.add(pair(AnteIds.CHARTERY, Factions.TRITACHYON));
		for (String[] p : buildNeutralPairs()) {
			pairs.add(p);
		}
		return pairs;
	}

	protected static List<String[]> buildNeutralPairs() {
		List<String[]> pairs = new ArrayList<String[]>();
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

	/** Factions the earlier war lock kept out of new random wars. */
	protected static Set<String> getExcludedFactionIds() {
		Set<String> ids = new LinkedHashSet<String>();
		ids.add(Factions.PERSEAN);
		ids.add(Factions.LUDDIC_CHURCH);
		if (isDiktatInPlay()) {
			ids.add(Factions.DIKTAT);
		}
		return ids;
	}

	/**
	 * Every faction that can be picked for a vanilla random war, plus the war factions
	 * even if a save is missing the engages-in-hostilities flag.
	 */
	protected static Set<String> getSuppressedFactionIds() {
		Set<String> ids = new LinkedHashSet<String>();
		ids.addAll(getExcludedFactionIds());
		ids.add(Factions.HEGEMONY);
		ids.add(Factions.TRITACHYON);
		ids.add(Factions.INDEPENDENT);
		ids.add(AnteIds.CHARTERY);
		List<FactionAPI> factions = Global.getSector().getAllFactions();
		for (int i = 0; i < factions.size(); i++) {
			FactionAPI faction = factions.get(i);
			if (faction == null || faction.isPlayerFaction()) continue;
			JSONObject custom = faction.getCustom();
			if (custom != null && custom.optBoolean(Factions.CUSTOM_ENGAGES_IN_HOSTILITIES)) {
				ids.add(faction.getId());
			}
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
			if (interval == null) {
				interval = new IntervalUtil(ENFORCE_INTERVAL_DAYS, ENFORCE_INTERVAL_DAYS);
			}
			float days = Global.getSector().getClock().convertToDays(amount);
			interval.advance(days);
			if (!interval.intervalElapsed()) return;
			applyWartimePolicy();
		}
	}
}
