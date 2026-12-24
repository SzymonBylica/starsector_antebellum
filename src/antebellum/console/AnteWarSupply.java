package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWSupplyFleetMission;

/**
 * AnteWarSupply [faction] [destination] [source]: spawn a supply fleet.
 * Empty args list the choices. "random" picks a faction, a source, and a destination.
 */
public class AnteWarSupply extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarSupply [faction] [destination] [source]. " + SAWSupplyFleetMission.describeOptions());
			return CommandResult.SUCCESS;
		}

		String result = SAWSupplyFleetMission.spawn(trimmed);
		Console.showMessage(result);
		if (result != null && (result.contains("failed") || result.contains("did not match")
				|| result.contains("already active") || result.contains("The Second AI War")
				|| result.contains("is missing") || result.contains("is not owned")
				|| result.contains("not a faction market") || result.contains("not a ")
				|| result.contains("No ") || result.contains("Use an optional"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
