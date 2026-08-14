/*
Structure for holding an audio sample.
*/
Sample {

	/* Constructor parameters */
	var filePath, <symbol, verbose;

	var buffer;

	// Constructor
	*new { |filePath, symbol = nil, verbose = false|
		^super.newCopyArgs(filePath, symbol, verbose).init()
	}

	init {
		if (symbol == nil) {
			symbol = filePath.asSymbol; // Eventually replace with just the file name (without extension?)
		}
	}

	load { |server|
		if (filePath != nil, {
			buffer = Buffer.read(server, filePath, action: { | bufferReference|
				if (verbose == true) {
					("[Sample] load " ++ symbol ++ " as " ++ bufferReference).postln;
				};
			});
		}, {
			buffer = Buffer.alloc(server, numFrames: 0, numChannels: 2, completionMessage: { |bufferReference|
				if (verbose == true) {
					("[Sample] load nil as " ++ bufferReference).postln;
				}
			});
		})
	}

	getBufNum {
		^buffer.bufnum;
	}

	// ----------------------------------------------------------------
	/* Convenience methods */

	// ----------------------------------------------------------------
}