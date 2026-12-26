package antebellum.intel.saw;

import java.util.Locale;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

import antebellum.intel.saw.SAWDisruptPlanetPairs.ResolveResult;

/**
 * Tactical-attack targets. Each target uses the existing disrupt-raid source for that world.
 * Tibicena is attacked from Jangala. Nachiketa is attacked from Culann.
 * Culann is attacked from Jangala. Ragnar Complex is attacked from Culann.
 * A missing or recaptured source is not replaced with another world.
 */
public class SAWTacticalAttackTargets {

	public static final String[][] PAIRS = {
			{"jangala", "tibicena"},
			{"culann", "nachiketa"},
			{"jangala", "culann"},
			{"culann", "ragnar_complex"},
	};

	public static final String[][] PAIR_NAMES = {
			{"Jangala", "Tibicena"},
			{"Culann", "Nachiketa"},
			{"Jangala", "Culann"},
			{"Culann", "Ragnar Complex"},
	};

	/** Starting weight for every tactical target. Random picks use these weights. */
	public static final int[] WEIGHTS = {10, 10, 10, 10};

	public static final String[] PAIR_ATTACKERS = {
			Factions.HEGEMONY,
			Factions.TRITACHYON,
			Factions.HEGEMONY,
			Factions.TRITACHYON,
	};

	private SAWTacticalAttackTargets() {
	}

	public static int targetCount() {
		return PAIRS.length;
	}

	public static String describeTargets() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < PAIRS.length; i++) {
			if (i > 0) sb.append("; ");
			sb.append(i + 1).append(") ").append(PAIR_NAMES[i][1]).append(" from ").append(PAIR_NAMES[i][0])
					.append(" [").append(PAIRS[i][1]).append("]");
		}
		return sb.toString();
	}

	/**
	 * Resolve a debug argument to a target index, or -1 if it is empty / unknown.
	 * Accepts a target number, a target id or name, or "source target".
	 */
	public static int findTargetIndex(String args) {
		if (args == null) return -1;
		String raw = args.trim();
		if (raw.isEmpty() || "list".equalsIgnoreCase(raw) || "help".equalsIgnoreCase(raw)) return -1;

		if (raw.matches("[0-9]+")) {
			int number = Integer.parseInt(raw);
			if (number >= 1 && number <= PAIRS.length) return number - 1;
			return -1;
		}

		String norm = normalize(raw);
		for (int i = 0; i < PAIRS.length; i++) {
			String sourceId = PAIRS[i][0];
			String targetId = PAIRS[i][1];
			String sourceName = normalize(PAIR_NAMES[i][0]);
			String targetName = normalize(PAIR_NAMES[i][1]);
			if (norm.equals(targetId) || norm.equals(targetName)) return i;
			if ("ragnar_complex".equals(targetId) && ("ragnar".equals(norm) || "ragnar complex".equals(norm))) return i;
			if (norm.equals(sourceId + " " + targetId) || norm.equals(sourceName + " " + targetName)
					|| norm.equals(sourceId + "->" + targetId) || norm.equals(sourceName + "->" + targetName)) {
				return i;
			}
		}
		return -1;
	}

	public static ResolveResult resolve(int targetIndex) {
		ResolveResult result = new ResolveResult();
		result.pairIndex = targetIndex;
		if (targetIndex < 0 || targetIndex >= PAIRS.length) {
			result.error = "Unknown target. Use: " + describeTargets();
			return result;
		}

		String sourceId = PAIRS[targetIndex][0];
		String targetId = PAIRS[targetIndex][1];
		String sourceName = PAIR_NAMES[targetIndex][0];
		String targetName = PAIR_NAMES[targetIndex][1];
		String attacker = PAIR_ATTACKERS[targetIndex];
		String defender = SAWDisruptPlanetPairs.opposingFaction(attacker);

		result.source = lookupMarket(sourceId);
		result.target = lookupMarket(targetId);
		if (result.source == null) {
			result.error = sourceName + " did not match a market (expected id " + sourceId
					+ "). Not substituting a different world.";
			return result;
		}
		if (result.target == null) {
			result.error = targetName + " did not match a market (expected id " + targetId
					+ "). Not substituting a different world.";
			return result;
		}
		if (!attacker.equals(result.source.getFactionId())) {
			result.error = result.source.getName() + " is owned by " + result.source.getFactionId()
					+ "; this tactical attack needs " + attacker + " to still own the source.";
			return result;
		}
		if (defender == null || !defender.equals(result.target.getFactionId())) {
			result.error = result.target.getName() + " is owned by " + result.target.getFactionId()
					+ "; this tactical attack needs " + defender + " to still own the target.";
			return result;
		}
		if (SAWHostileActRecord.alreadyBombarded(result.target)) {
			result.error = result.target.getName() + " has already been tactically bombarded this war.";
			return result;
		}

		result.attackerFactionId = attacker;
		result.ok = true;
		return result;
	}

	protected static MarketAPI lookupMarket(String expectedId) {
		MarketAPI exact = Global.getSector().getEconomy().getMarket(expectedId);
		if (exact != null && exact.isInEconomy()) return exact;
		if (Global.getSector().getEntityById(expectedId) != null
				&& Global.getSector().getEntityById(expectedId).getMarket() != null
				&& Global.getSector().getEntityById(expectedId).getMarket().isInEconomy()) {
			return Global.getSector().getEntityById(expectedId).getMarket();
		}
		return null;
	}

	protected static String normalize(String s) {
		if (s == null) return "";
		return s.toLowerCase(Locale.ROOT).replace("_", " ").replace("-", " ").replaceAll("\\s+", " ").trim();
	}
}
