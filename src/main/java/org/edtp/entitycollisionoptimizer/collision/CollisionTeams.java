package org.edtp.entitycollisionoptimizer.collision;

/** All dimensions using a scoreboard share its team membership and collision rules. */
public interface CollisionTeams {
    long eco$teamRevision();
    void eco$invalidateTeams();
}
