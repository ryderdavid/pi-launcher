// The thread that turns one web page into text. See pageText in web.ts.
import { parentPort, workerData } from "node:worker_threads";
import { htmlToText } from "./web.ts";

parentPort!.postMessage(htmlToText(workerData.html));
