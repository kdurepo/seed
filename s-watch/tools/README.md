# Off-device preview

`Preview.java` renders the watch screen without a device: the real `Reconstruction`, mesh and pose code with synthetic demo input, and the HUD layout ported from `NativeScreen` to Java2D. It writes one PNG per card (`stills`) or animation frames (`demo`).

```
cd app/src/main/java/app/s/wear
javac -cp json.jar -d /tmp/pv Lin.java BodyModel.java KirchhoffNetwork.java KirchhoffHelmholtz.java BodyMesh.java PoseEstimator.java PersonalModel.java BodyPINN.java Reconstruction.java VcgPrior.java ../../../../../../../tools/Preview.java
java -cp /tmp/pv:json.jar app.s.wear.Preview out/ ../../../../res/raw/vcg_model.json stills
```
