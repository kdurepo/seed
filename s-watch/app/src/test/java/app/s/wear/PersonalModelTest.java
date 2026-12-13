package app.s.wear;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class PersonalModelTest {
    /** Continual RLS learning: a predictable raw signal gets a rising predictive skill. */
    @Test public void rawChannelSkillRises() {
        PersonalModel m = new PersonalModel();
        java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < 4000; i++) m.observe("PPG/GREEN", 1000 + 40 * Math.sin(i * .2) + r.nextGaussian());
        assertTrue(m.channels.get("PPG/GREEN").skill() > .9);
        for (int i = 0; i < 4000; i++) m.observe("noise", r.nextGaussian());
        assertTrue(m.channels.get("noise").skill() < .2); // white noise is not predictable: no fake confidence
    }

    /** Pulse arrival times sharpen the PWV estimate, down to a floor set by the unmeasured PEP. */
    @Test public void pulseWaveVelocityConvergesWithFloor() {
        PersonalModel m = new PersonalModel();
        double before = m.pwvSdRatio();
        double truePwv = 9.0;
        java.util.Random r = new java.util.Random(2);
        for (int i = 0; i < 400; i++) m.pulseArrival(PersonalModel.PEP_MEAN + PersonalModel.ARM_PATH / truePwv + .01 * r.nextGaussian());
        assertTrue(m.pwvSdRatio() < before);
        assertTrue(m.pwvSdRatio() >= Math.sqrt(PersonalModel.floorS()) / PersonalModel.S_PRIOR_SD - 1e-9);
        assertEquals(truePwv, m.pwv(), 1.0);
    }

    /** Learned state survives a save/load round trip. */
    @Test public void persistence() throws Exception {
        PersonalModel m = new PersonalModel();
        for (int i = 0; i < 300; i++) m.observe("x", Math.sin(i * .3));
        m.pulseArrival(.2); m.stride(.5);
        PersonalModel n = new PersonalModel();
        n.load(new JSONObject(m.save().toString()));
        assertEquals(m.pwv(), n.pwv(), 1e-12);
        assertEquals(m.samples, n.samples);
        assertEquals(m.channels.get("x").skill(), n.channels.get("x").skill(), 1e-12);
    }

    /** Whole body responds: raising the left arm sideways makes the torso lean the other way (moment balance). */
    @Test public void balanceCounterLean() {
        PoseEstimator p = new PoseEstimator();
        p.shoulderAbd = 1.5; p.elbowFlex = 0;
        double[][] r = p.rotations(0);
        double[] up = PoseEstimator.apply(r[BodyModel.SPINE], new double[]{0, 1, 0});
        assertTrue("spine should lean right (-x), got " + up[0], up[0] < 0);
    }

    /** Sitting lowers the pelvis and bends hips and knees. */
    @Test public void sittingPose() {
        PoseEstimator p = new PoseEstimator();
        p.sitting = 1;
        double[][] r = p.rotations(0);
        double[][] pos = PoseEstimator.positions(r, p.rootOffset());
        assertTrue(pos[BodyModel.PELVIS][1] < .6);
        assertTrue(pos[BodyModel.L_KN][2] > pos[BodyModel.L_HIP][2] + .3); // thigh forward
    }

    /** With a rotation vector the arm IK matches the full 3D forearm direction, not just elevation. */
    @Test public void fullDirectionIk() {
        PoseEstimator p = new PoseEstimator();
        long t = 1000;
        for (int i = 0; i < 50; i++) p.accel(0, 0, 9.81, t + i * 20); // screen up
        // identity quaternion: device x (towards the hand) = world x; torso heading learned as world x as well
        for (int i = 0; i < 5000; i++) p.personal.heading(0, 1);
        p.rotation(0, 0, 0, 1, t + 1000);
        p.update(t + 1000);
        double[] f = PoseEstimator.direction(new double[]{p.shoulderFlex, p.shoulderAbd, p.humeralRot, p.elbowFlex});
        assertEquals(0, Math.asin(f[1]), .15);   // horizontal forearm
        assertTrue(f[2] > .7);                    // pointing forward
        assertTrue(p.confidence[PoseEstimator.CONF_LEFT_ARM] > .6);
    }

    /** Learning the personal PWV raises the pulse-map confidence on the same data. */
    @Test public void learnedPwvRaisesConfidence() {
        Reconstruction r = new Reconstruction();
        double[][] ppg = new double[2][250];
        for (int i = 0; i < 250; i++) { ppg[0][i] = i * 8; ppg[1][i] = 1000 - 50 * Reconstruction.template((i * 8 / 1000.0 * 1.2) % 1); }
        r.update(null, "", ppg, "PPG/GREEN", 72, null, false);
        double before = r.snapshot().bloodMeanConf;
        for (int i = 0; i < 500; i++) r.personal.pulseArrival(PersonalModel.PEP_MEAN + PersonalModel.ARM_PATH / 8.0);
        r.update(null, "", ppg, "PPG/GREEN", 72, null, false);
        assertTrue(r.snapshot().bloodMeanConf > before);
    }

    /** A measured sideways reach moves the rest of the body: torso twists, head follows the moving hand, right arm swings. */
    @Test public void wholeBodyFollowsArm() {
        PoseEstimator p = new PoseEstimator();
        p.shoulderFlex = 1.3; p.shoulderAbd = .9; p.elbowFlex = .1;
        for (int i = 0; i < 12; i++) p.gyro(2, 0, 0, i * 20);
        double maxTwist = 0, maxNeck = 0, maxRArm = 0;
        for (int k = 0; k < 90; k++) {
            double[][] r = p.rotations(1000 + k * 33L);
            maxTwist = Math.max(maxTwist, Math.abs(Math.atan2(r[BodyModel.SPINE][2], r[BodyModel.SPINE][8])));
            maxNeck = Math.max(maxNeck, Math.abs(Math.atan2(r[BodyModel.NECK][2], r[BodyModel.NECK][8])));
            maxRArm = Math.max(maxRArm, Math.abs(Math.atan2(r[BodyModel.R_SH][7], r[BodyModel.R_SH][8])));
        }
        assertTrue("torso twist " + maxTwist, maxTwist > .08);
        assertTrue("head yaw " + maxNeck, maxNeck > .1);
        assertTrue("right arm swing " + maxRArm, maxRArm > .03);
    }

    /** Standing still is not frozen: weight shifts between the legs and the chest breathes (labelled prior). */
    @Test public void idleBodyIsAlive() {
        PoseEstimator p = new PoseEstimator();
        double maxKneeDiff = 0, minChest = 1e9, maxChest = -1e9;
        for (int k = 0; k < 400; k++) {
            double[][] r = p.rotations(1000 + k * 50L);
            maxKneeDiff = Math.max(maxKneeDiff, Math.abs(Math.atan2(r[BodyModel.L_KN][7], r[BodyModel.L_KN][8]) - Math.atan2(r[BodyModel.R_KN][7], r[BodyModel.R_KN][8])));
            double c = Math.atan2(r[BodyModel.CHEST][7], r[BodyModel.CHEST][8]); minChest = Math.min(minChest, c); maxChest = Math.max(maxChest, c);
        }
        assertTrue("weight shift " + maxKneeDiff, maxKneeDiff > .1);
        assertTrue("breathing " + (maxChest - minChest), maxChest - minChest > .04);
    }
}
