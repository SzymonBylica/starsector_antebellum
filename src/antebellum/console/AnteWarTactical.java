package antebellum.console;

import java.util.Random;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWTacticalAttackMission;
import antebellum.intel.saw.SAWTacticalAttackTargets;
import antebellum.intel.saw.SAWTargetWeights;

/**
 * AnteWarTactical [target]: spawn a tactical-attack combat mission.
 * Target may be a target number, a target name/id, or "source target". Empty args list the targets; "random" picks one.
 */
public class AnteWarTactical extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarTactical <target>. Targets: " + SAWTacticalAttackTargets.describeTargets()
					+ ". Use random to pick one.");
			return CommandResult.SUCCESS;
		}

		int targetIndex;
		if ("random".equalsIgnoreCase(trimmed)) {
			targetIndex = SAWTargetWeights.pick(new Random(), SAWTacticalAttackTargets.WEIGHTS);
		} else {
			targetIndex = SAWTacticalAttackTargets.findTargetIndex(trimmed);
			if (targetIndex < 0) {
				Console.showMessage("Unknown target \"" + trimmed + "\". Use: "
						+ SAWTacticalAttackTargets.describeTargets() + ", or random.");
				return CommandResult.BAD_SYNTAX;
			}
		}

		String result = SAWTacticalAttackMission.spawn(targetIndex);
		Console.showMessage(result);
		if (result != null && (result.contains("failed at") || result.contains("did not match") || result.startsWith("Failed")
				|| result.contains("The Second AI War") || result.contains("must be")
				|| result.contains("already active") || result.contains("still own"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
