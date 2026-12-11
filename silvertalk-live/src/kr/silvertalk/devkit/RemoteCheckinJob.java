package kr.silvertalk.devkit;

import android.app.job.JobParameters;
import android.app.job.JobService;

public final class RemoteCheckinJob extends JobService {
  @Override public boolean onStartJob(JobParameters params){
    RemoteDevice remote=((LiveApp)getApplication()).remote;
    return remote!=null&&remote.tick(()->jobFinished(params,false));
  }

  @Override public boolean onStopJob(JobParameters params){return false;}
}
