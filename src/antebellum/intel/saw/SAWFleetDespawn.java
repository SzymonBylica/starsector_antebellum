package antebellum.intel.saw;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.util.Misc;

/**
 * Vanilla despawn flies the fleet into the planet or station. A fade in orbit skips that.
 * If the fleet is not in the same location as the planet, it fades instead.
 */
public class SAWFleetDespawn {

	private SAWFleetDespawn() {
	}

	public static void into(CampaignFleetAPI fleet, SectorEntityToken planet) {
		if (fleet == null) return;
		if (planet == null || fleet.getContainingLocation() == null
				|| fleet.getContainingLocation() != planet.getContainingLocation()) {
			fade(fleet);
			return;
		}
		if (fleet.isDespawning()) return;
		try {
			if (fleet.getOrbit() != null) {
				fleet.setOrbit(null);
				if (fleet.getVelocity() != null) fleet.getVelocity().set(0f, 0f);
			}
			fleet.clearAssignments();
			fleet.setNoAutoDespawn(Boolean.FALSE);
			fleet.addAssignment(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, planet, 1000f, "standing down");
		} catch (Exception e) {
			fade(fleet);
		}
	}

	public static boolean finished(CampaignFleetAPI fleet) {
		return fleet == null || !fleet.isAlive() || fleet.isDespawning() || fleet.getContainingLocation() == null;
	}

	public static boolean needsLandingOrder(CampaignFleetAPI fleet, SectorEntityToken planet) {
		if (finished(fleet) || planet == null) return false;
		if (fleet.getCurrentAssignment() == null) return true;
		if (fleet.getCurrentAssignment().getAssignment() != FleetAssignment.GO_TO_LOCATION_AND_DESPAWN) return true;
		return fleet.getCurrentAssignment().getTarget() != planet;
	}

	public static void fade(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		try {
			if (fleet.getContainingLocation() != null) Misc.fadeAndExpire(fleet);
			else fleet.despawn();
		} catch (Exception e) {
			fleet.despawn();
		}
	}
}
