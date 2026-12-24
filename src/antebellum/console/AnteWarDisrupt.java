package antebellum.console;

import java.util.Random;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWDisruptPlanetMission;
import antebellum.intel.saw.SAWDisruptPlanetPairs;
import antebellum.intel.saw.SAWTargetWeights;

/**
 * AnteWarDisrupt [pair]: spawn a disrupt-planet combat mission.
 * Pair may be a pair number, a unique source name/id, or "source target". Empty args list the pairs; "random" picks one.
 */
public class AnteWarDisrupt extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarDisrupt <pair>. Pairs: " + SAWDisruptPlanetPairs.describePairs()
					+ ". Use random to pick one.");
			return CommandResult.SUCCESS;
		}

		int pairIndex;
		if ("random".equalsIgnoreCase(trimmed)) {
			pairIndex = SAWTargetWeights.pick(new Random(), SAWDisruptPlanetPairs.WEIGHTS);
		} else {
			pairIndex = SAWDisruptPlanetPairs.findPairIndex(trimmed);
			if (pairIndex < 0) {
				if (SAWDisruptPlanetPairs.sourceNameIsAmbiguous(trimmed)) {
					Console.showMessage("\"" + trimmed + "\" starts more than one raid. Use source and target: "
							+ SAWDisruptPlanetPairs.describePairs() + ", or random.");
				} else {
					Console.showMessage("Unknown pair \"" + trimmed + "\". Use: "
							+ SAWDisruptPlanetPairs.describePairs() + ", or random.");
				}
				return CommandResult.BAD_SYNTAX;
			}
		}

		String result = SAWDisruptPlanetMission.spawn(pairIndex);
		Console.showMessage(result);
		if (result != null && (result.contains("failed at") || result.contains("did not match") || result.startsWith("Failed")
				|| result.contains("The Second AI War") || result.contains("must be")
				|| result.contains("both owned") || result.contains("already active")
				|| result.contains("still own"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
