package io.dsh.smartalbum;

/** One row of the local photo index, enriched with on-device OCR and image labels. */
public class PhotoItem {
    public long id;
    public String name = "";
    public String bucket = "";
    public String relPath = "";
    public long dateTaken;
    public long dateAdded;
    public int width;
    public int height;
    public long size;
    public String mime = "";
    public int status;
    public String ocrText = "";
    public String ocrNorm = "";
    public String labelsEn = "";
    public String labelsZh = "";
    public String labelsDisplay = "";
}
