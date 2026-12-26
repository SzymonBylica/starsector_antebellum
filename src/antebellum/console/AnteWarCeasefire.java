package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWCeasefire;

/**
 * AnteWarCeasefire: show the ceasefire flag, or start the temporary ceasefire.
 * Empty or status prints the flag. start signs the ceasefire for 7 days.
 */
public class AnteWarCeasefire extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "status".equalsIgnoreCase(trimmed) || "flag".equalsIgnoreCase(trimmed)
				|| "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage(SAWCeasefire.describe());
			return CommandResult.SUCCESS;
		}
		if ("start".equalsIgnoreCase(trimmed) || "sign".equalsIgnoreCase(trimmed)) {
			CommandResult inactive = requireActive();
			if (inactive != null) return inactive;
			if (SAWCeasefire.isActive()) {
				Console.showMessage("The ceasefire is already signed. " + SAWCeasefire.describe());
				return CommandResult.SUCCESS;
			}
			if (!SAWCeasefire.start()) {
				Console.showMessage("Could not start the ceasefire.");
				return CommandResult.ERROR;
			}
			Console.showMessage(SAWCeasefire.describe());
			return CommandResult.SUCCESS;
		}
		Console.showMessage("AnteWarCeasefire [start|status]. Empty prints the ceasefire flag. start signs the temporary ceasefire.");
		return CommandResult.BAD_SYNTAX;
	}
}
