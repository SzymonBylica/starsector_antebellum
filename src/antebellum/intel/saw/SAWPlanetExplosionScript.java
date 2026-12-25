package antebellum.intel.saw;

import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.impl.campaign.PlanetExplosionScript;

/**
 * Vanilla {@link PlanetExplosionScript} is the animation used when Sindria is destroyed.
 * That script hardcodes the Sindria exploded description, so this subclass replaces it
 * with the description for the world that was actually destroyed.
 */
public class SAWPlanetExplosionScript extends PlanetExplosionScript {

	protected String descIdAfter;

	public SAWPlanetExplosionScript(PlanetAPI planet, String descIdAfter) {
		super(planet);
		this.descIdAfter = descIdAfter;
	}

	public PlanetAPI getPlanet() {
		return planet;
	}

	@Override
	protected Object readResolve() {
		super.readResolve();
		return this;
	}

	@Override
	public void advance(float amount) {
		super.advance(amount);
		if (planet != null && descIdAfter != null
				&& "planet_sindria_exploded".equals(planet.getCustomDescriptionId())) {
			planet.setCustomDescriptionId(descIdAfter);
		}
	}
}
