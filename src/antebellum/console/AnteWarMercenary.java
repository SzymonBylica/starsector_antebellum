package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWMercenaryRaidMission;

/**
 * AnteWarMercenary [source] [faction] [system]: spawn a mercenary raider.
 * Empty args list the choices. "random" picks a source, a warring faction, and a system.
 */
public class AnteWarMercenary extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarMercenary [source] [faction] [system]. " + SAWMercenaryRaidMission.describeOptions());
			return CommandResult.SUCCESS;
		}

		String result = SAWMercenaryRaidMission.spawn(trimmed);
		Console.showMessage(result);
		if (result != null && (result.contains("failed") || result.contains("did not match")
				|| result.contains("already active") || result.contains("The Second AI War")
				|| result.contains("is missing") || result.contains("is not a League")
				|| result.contains("Two ") || result.contains("No League")
				|| result.contains("No enemy star system") || result.contains("is not enemy space"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
