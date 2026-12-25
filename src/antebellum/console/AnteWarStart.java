package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SecondAIWar;

public class AnteWarStart extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		if (SecondAIWar.hasEnded()) {
			Console.showMessage("The Second AI War has already ended and cannot be started again.");
			return CommandResult.ERROR;
		}
		if (!SecondAIWar.start(null)) {
			Console.showMessage("The Second AI War event is already running.");
			return CommandResult.ERROR;
		}
		Console.showMessage(SecondAIWar.getStatus());
		return CommandResult.SUCCESS;
	}
}
