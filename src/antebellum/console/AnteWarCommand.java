package antebellum.console;

import org.lazywizard.console.BaseCommand;
import org.lazywizard.console.Console;

import antebellum.intel.saw.SecondAIWar;

/** Shared checks for the Second AI War console commands (Console Commands by LazyWizard). */
public abstract class AnteWarCommand implements BaseCommand {

	@Override
	public CommandResult runCommand(String args, CommandContext context) {
		if (!context.isInCampaign() && !context.isInMarket()) {
			Console.showMessage("This command can only be used in the campaign.");
			return CommandResult.WRONG_CONTEXT;
		}
		return run(args == null ? "" : args.trim());
	}

	protected abstract CommandResult run(String args);

	protected static Integer parsePoints(String args) {
		String s = args.startsWith("+") ? args.substring(1) : args;
		try {
			return Integer.valueOf(s);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	protected static CommandResult requireActive() {
		if (SecondAIWar.isActive()) return null;
		Console.showMessage("The Second AI War event is not running. Use AnteWarStart first.");
		return CommandResult.ERROR;
	}
}
