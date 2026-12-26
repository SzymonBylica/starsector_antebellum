package antebellum.intel.saw;

import java.awt.Color;

import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventFactor;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseFactorTooltip;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator;
import com.fs.starfarer.api.util.Misc;

/**
 * Monthly unrestricted-warfare devastation. +12 before Hanan Pacha is destroyed,
 * +4 after that, and 0 while the temporary ceasefire is active.
 */
public class SAWDevastationMonthlyFactor extends BaseEventFactor {

	@Override
	public int getProgress(BaseEventIntel intel) {
		return SAWDevastationScore.monthlyPoints();
	}

	@Override
	public boolean shouldShow(BaseEventIntel intel) {
		return true;
	}

	@Override
	public String getDesc(BaseEventIntel intel) {
		if (SAWDevastationScore.hananDestroyed()) return "War across the sector";
		return "Unrestricted warfare";
	}

	@Override
	public Color getDescColor(BaseEventIntel intel) {
		if (getProgress(intel) == 0) return Misc.getGrayColor();
		return Misc.getTextColor();
	}

	@Override
	public TooltipCreator getMainRowTooltip(BaseEventIntel intel) {
		return new BaseFactorTooltip() {
			@Override
			public void createTooltip(TooltipMakerAPI tooltip, boolean expanded, Object tooltipParam) {
				if (SAWCeasefire.isActive()) {
					tooltip.addPara("The temporary ceasefire pauses the monthly devastation tick.", 0f);
					return;
				}
				if (SAWDevastationScore.hananDestroyed()) {
					tooltip.addPara("After the destruction of Hanan Pacha, war across the sector adds "
							+ SAWDevastationScore.MONTHLY_AFTER_HANAN + " devastation each month.", 0f);
					return;
				}
				tooltip.addPara("Before Hanan Pacha is destroyed, unrestricted warfare adds "
						+ SAWDevastationScore.MONTHLY_BEFORE_HANAN + " devastation each month.", 0f);
			}
		};
	}
}
