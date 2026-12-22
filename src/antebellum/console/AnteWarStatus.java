package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SecondAIWar;

public class AnteWarStatus extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		Console.showMessage(SecondAIWar.getStatus());
		return CommandResult.SUCCESS;
	}
}
