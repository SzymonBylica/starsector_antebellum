package antebellum.intel.saw;

import java.awt.Color;

import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventFactor;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseFactorTooltip;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator;
import com.fs.starfarer.api.util.Misc;

/** Flat monthly contribution with fixed text. Template for the real factors (fleet strength, attrition, ...). */
public class SAWMonthlyFactor extends BaseEventFactor {

	protected String desc;
	protected String tooltip;
	protected int points;

	public SAWMonthlyFactor(String desc, String tooltip, int points) {
		this.desc = desc;
		this.tooltip = tooltip;
		this.points = points;
	}

	@Override
	public int getProgress(BaseEventIntel intel) {
		return points;
	}

	@Override
	public boolean shouldShow(BaseEventIntel intel) {
		return true;
	}

	@Override
	public String getDesc(BaseEventIntel intel) {
		return desc;
	}

	@Override
	public Color getDescColor(BaseEventIntel intel) {
		if (points == 0) return Misc.getGrayColor();
		return Misc.getTextColor();
	}

	@Override
	public TooltipCreator getMainRowTooltip(BaseEventIntel intel) {
		return new BaseFactorTooltip() {
			@Override
			public void createTooltip(TooltipMakerAPI tooltipMaker, boolean expanded, Object tooltipParam) {
				tooltipMaker.addPara(tooltip, 0f);
			}
		};
	}
}
