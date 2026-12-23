package antebellum.intel.saw;

import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseFactorTooltip;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseOneTimeFactor;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator;

/** One-time balance change from a Second AI War combat mission. */
public class SAWMissionFactor extends BaseOneTimeFactor {

	protected String desc;
	protected String tooltip;

	public SAWMissionFactor(int points, String desc, String tooltip) {
		super(points);
		this.desc = desc;
		this.tooltip = tooltip;
	}

	@Override
	public String getDesc(BaseEventIntel intel) {
		return desc;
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
