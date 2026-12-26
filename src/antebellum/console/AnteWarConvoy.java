package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWAlliedConvoyMission;

/**
 * AnteWarConvoy [source]: spawn an allied supply convoy.
 * Empty args list the choices. "random" picks a valid source.
 */
public class AnteWarConvoy extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarConvoy [source]. " + SAWAlliedConvoyMission.describeOptions());
			return CommandResult.SUCCESS;
		}

		String result = SAWAlliedConvoyMission.spawn(trimmed);
		Console.showMessage(result);
		if (result != null && (result.contains("failed") || result.contains("did not match")
				|| result.contains("already active") || result.contains("already has")
				|| result.contains("The Second AI War")
				|| result.contains("is missing") || result.contains("is not owned")
				|| result.contains("not a faction market") || result.contains("not a ")
				|| result.contains("No ") || result.contains("Use a source"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
