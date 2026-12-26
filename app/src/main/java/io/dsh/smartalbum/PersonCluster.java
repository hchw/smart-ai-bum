package io.dsh.smartalbum;

/** A group of similar faces discovered completely on-device. No identity/name is inferred. */
public class PersonCluster {
    public long id;
    public int faceCount;
    public int photoCount;
    public int coverFaceId;
    public long coverPhotoId;
    public String coverThumb = "";
}
