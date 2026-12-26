package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

/**
 * Disrupt-planet pairs. Source world launches the raid; target world is raided.
 * Market / entity ids are the Antebellum map ids (vanilla generation ids, unchanged by the map pass).
 * Yama is the Naraka world {@code yama}, not a Yma market.
 */
public class SAWDisruptPlanetPairs {

	public static final String[][] PAIRS = {
			{"culann", "nachiketa"},
			{"eochu_bres", "qaras"},
			{"jangala", "tibicena"},
			{"culann", "raesvelg"},
			{"eochu_bres", "yama"},
			{"chicomoztoc", "eochu_bres"},
			{"ragnar_complex", "skathi"},
			{"arcadia_station", "port_tse"},
	};

	public static final String[][] PAIR_NAMES = {
			{"Culann", "Nachiketa"},
			{"Eochu Bres", "Qaras"},
			{"Jangala", "Tibicena"},
			{"Culann", "Raesvelg"},
			{"Eochu Bres", "Yama"},
			{"Chicomoztoc", "Eochu Bres"},
			{"Ragnar Complex", "Skathi"},
			{"Citadel Arcadia", "Port Tse Franchise Station"},
	};

	/** Starting weight for every disrupt pair. Random picks use these weights. */
	public static final int[] WEIGHTS = {10, 10, 10, 10, 10, 10, 10, 10};

	/** Intended attacker for each pair. Validity requires the source to still be owned by this faction. */
	public static final String[] PAIR_ATTACKERS = {
			Factions.TRITACHYON,
			Factions.TRITACHYON,
			Factions.HEGEMONY,
			Factions.TRITACHYON,
			Factions.TRITACHYON,
			Factions.HEGEMONY,
			Factions.HEGEMONY,
			Factions.HEGEMONY,
	};

	private SAWDisruptPlanetPairs() {
	}

	public static int pairCount() {
		return PAIRS.length;
	}

	public static String opposingFaction(String attackerFactionId) {
		if (Factions.TRITACHYON.equals(attackerFactionId)) return Factions.HEGEMONY;
		if (Factions.HEGEMONY.equals(attackerFactionId)) return Factions.TRITACHYON;
		return null;
	}

	public static String describePairs() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < PAIRS.length; i++) {
			if (i > 0) sb.append("; ");
			sb.append(i + 1).append(") ").append(PAIR_NAMES[i][0]).append(" -> ").append(PAIR_NAMES[i][1])
					.append(" [").append(PAIRS[i][0]).append(" -> ").append(PAIRS[i][1]).append("]");
		}
		return sb.toString();
	}

	/**
	 * Resolve a debug argument to a pair index, or -1 if it is empty / unknown / ambiguous.
	 * Accepts a pair number, a unique source id or name, or "source target".
	 */
	public static int findPairIndex(String args) {
		if (args == null) return -1;
		String raw = args.trim();
		if (raw.isEmpty() || "list".equalsIgnoreCase(raw) || "help".equalsIgnoreCase(raw)) return -1;

		if (raw.matches("[0-9]+")) {
			int number = Integer.parseInt(raw);
			if (number >= 1 && number <= PAIRS.length) return number - 1;
			return -1;
		}

		String norm = normalize(raw);
		int exact = -1;
		int sourceMatches = 0;
		int sourceIndex = -1;
		for (int i = 0; i < PAIRS.length; i++) {
			String sourceId = PAIRS[i][0];
			String targetId = PAIRS[i][1];
			String sourceName = normalize(PAIR_NAMES[i][0]);
			String targetName = normalize(PAIR_NAMES[i][1]);
			if (norm.equals(sourceId + " " + targetId) || norm.equals(sourceName + " " + targetName)
					|| norm.equals(sourceId + targetId) || norm.equals(sourceName + targetName)
					|| norm.equals(sourceId + "->" + targetId) || norm.equals(sourceName + "->" + targetName)) {
				exact = i;
			}
			if (norm.equals(sourceId) || norm.equals(sourceName)) {
				sourceMatches++;
				sourceIndex = i;
			}
		}
		if (exact >= 0) return exact;
		if (sourceMatches == 1) return sourceIndex;
		return -1;
	}

	public static boolean sourceNameIsAmbiguous(String args) {
		if (args == null) return false;
		String norm = normalize(args.trim());
		if (norm.isEmpty()) return false;
		int matches = 0;
		for (int i = 0; i < PAIRS.length; i++) {
			if (norm.equals(PAIRS[i][0]) || norm.equals(normalize(PAIR_NAMES[i][0]))) matches++;
		}
		return matches > 1;
	}

	public static ResolveResult resolve(int pairIndex) {
		ResolveResult result = new ResolveResult();
		result.pairIndex = pairIndex;
		if (pairIndex < 0 || pairIndex >= PAIRS.length) {
			result.error = "Unknown pair. Use: " + describePairs();
			return result;
		}

		String sourceId = PAIRS[pairIndex][0];
		String targetId = PAIRS[pairIndex][1];
		String sourceName = PAIR_NAMES[pairIndex][0];
		String targetName = PAIR_NAMES[pairIndex][1];
		String attacker = PAIR_ATTACKERS[pairIndex];
		String defender = opposingFaction(attacker);

		MarketLookup sourceLookup = lookupMarket(sourceId, sourceName);
		MarketLookup targetLookup = lookupMarket(targetId, targetName);
		result.source = sourceLookup.market;
		result.target = targetLookup.market;
		if (result.source == null) {
			result.error = missingMessage(sourceName, sourceId, sourceLookup);
			return result;
		}
		if (result.target == null) {
			result.error = missingMessage(targetName, targetId, targetLookup);
			return result;
		}
		if (!attacker.equals(result.source.getFactionId())) {
			result.error = result.source.getName() + " is owned by " + result.source.getFactionId()
					+ "; this raid needs " + attacker + " to still own the source.";
			return result;
		}
		if (defender == null || !defender.equals(result.target.getFactionId())) {
			result.error = result.target.getName() + " is owned by " + result.target.getFactionId()
					+ "; this raid needs " + defender + " to still own the target.";
			return result;
		}
		if (!SAWDisruptPlanetMission.hasUnscoredRaidIndustry(result.target)) {
			result.error = result.target.getName()
					+ " has no industry left that can be raided again this war.";
			return result;
		}

		result.attackerFactionId = attacker;
		result.ok = true;
		return result;
	}

	protected static String missingMessage(String displayName, String expectedId, MarketLookup lookup) {
		StringBuilder sb = new StringBuilder();
		sb.append(displayName).append(" did not match a market (expected id ").append(expectedId).append(").");
		if (lookup.closestId != null) {
			sb.append(" Closest id: ").append(lookup.closestId);
			if (lookup.closestName != null) sb.append(" (").append(lookup.closestName).append(")");
			sb.append(".");
		} else {
			sb.append(" No markets were loaded.");
		}
		sb.append(" Not substituting a different world.");
		return sb.toString();
	}

	protected static MarketLookup lookupMarket(String expectedId, String displayName) {
		MarketLookup lookup = new MarketLookup();
		MarketAPI exact = Global.getSector().getEconomy().getMarket(expectedId);
		if (exact != null && exact.isInEconomy()) {
			lookup.market = exact;
			return lookup;
		}
		if (Global.getSector().getEntityById(expectedId) != null
				&& Global.getSector().getEntityById(expectedId).getMarket() != null
				&& Global.getSector().getEntityById(expectedId).getMarket().isInEconomy()) {
			lookup.market = Global.getSector().getEntityById(expectedId).getMarket();
			return lookup;
		}

		int best = Integer.MAX_VALUE;
		for (MarketAPI market : Global.getSector().getEconomy().getMarketsCopy()) {
			if (market == null) continue;
			int dId = levenshtein(normalize(expectedId), normalize(market.getId()));
			int dName = market.getName() == null ? Integer.MAX_VALUE
					: levenshtein(normalize(displayName), normalize(market.getName()));
			int d = Math.min(dId, dName);
			if (d < best) {
				best = d;
				lookup.closestId = market.getId();
				lookup.closestName = market.getName();
			}
		}
		return lookup;
	}

	protected static String normalize(String s) {
		if (s == null) return "";
		return s.toLowerCase(Locale.ROOT).replace("_", " ").replace("-", " ").replaceAll("\\s+", " ").trim();
	}

	protected static int levenshtein(String a, String b) {
		int n = a.length();
		int m = b.length();
		int[] prev = new int[m + 1];
		int[] cur = new int[m + 1];
		for (int j = 0; j <= m; j++) prev[j] = j;
		for (int i = 1; i <= n; i++) {
			cur[0] = i;
			char ca = a.charAt(i - 1);
			for (int j = 1; j <= m; j++) {
				int cost = ca == b.charAt(j - 1) ? 0 : 1;
				cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
			}
			int[] tmp = prev;
			prev = cur;
			cur = tmp;
		}
		return prev[m];
	}

	public static class MarketLookup {
		public MarketAPI market;
		public String closestId;
		public String closestName;
	}

	public static class ResolveResult {
		public boolean ok;
		public int pairIndex;
		public MarketAPI source;
		public MarketAPI target;
		public String attackerFactionId;
		public String error;
	}

	public static List<String> pairHelpLines() {
		List<String> lines = new ArrayList<String>();
		for (int i = 0; i < PAIRS.length; i++) {
			lines.add((i + 1) + ": " + PAIR_NAMES[i][0] + " -> " + PAIR_NAMES[i][1]
					+ " (" + PAIRS[i][0] + " -> " + PAIRS[i][1] + ")");
		}
		return lines;
	}
}
