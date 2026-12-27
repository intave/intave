package de.jpx3.intave.world.raytrace;

import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;

public interface Raytracer {
  MovingObjectPosition raytrace(User user, RawVector3d eyeVector, RawVector3d targetVector);
}
