package org.m1132print;

import java.util.List;

/**
 * A document that can expose its pages as decoded images, for N-up composition.
 *
 * Returns an empty list when the document contains anything that is not a raster image: N-up currently
 * supports images only, and silently mixing PDFs would need a separate page raster pass.
 */
interface ImagePages {
    List<ImageSource> imagePages();
}
