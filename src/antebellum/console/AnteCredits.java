package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.debug.AnteDebugUtils;

public class AnteCredits extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		Integer amount = parsePoints(args);
		if (amount == null) amount = Integer.valueOf(AnteDebugUtils.DEFAULT_CREDIT_GRANT);
		if (amount == 0) return CommandResult.BAD_SYNTAX;
		AnteDebugUtils.addCredits(amount, null);
		Console.showMessage("Added " + amount + " credits.");
		return CommandResult.SUCCESS;
	}
}