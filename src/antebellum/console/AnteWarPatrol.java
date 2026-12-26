package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWAntiRaiderPatrolMission;

/**
 * AnteWarPatrol [target] [source]: spawn a Hegemony anti-raider patrol.
 * Empty args list the targets and sources. "random" picks a weighted target and a source.
 * The command can be run again while patrols are active, including to the same system, up to 10 patrols.
 */
public class AnteWarPatrol extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarPatrol <target> [source]. " + SAWAntiRaiderPatrolMission.describeOptions());
			return CommandResult.SUCCESS;
		}

		String result = SAWAntiRaiderPatrolMission.spawn(trimmed);
		Console.showMessage(result);
		if (result != null && (result.contains("failed") || result.contains("did not match")
				|| result.contains("already active") || result.contains("The Second AI War")
				|| result.contains("is missing") || result.contains("is not a Hegemony")
				|| result.contains("Two source") || result.contains("No Hegemony")
				|| result.contains("ceasefire"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
