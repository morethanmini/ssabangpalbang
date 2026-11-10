import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useRef, useState } from 'react';

import {
  getPhotoPreapproval,
  photoPreapprovalQueryKey,
} from '@/features/report/api/reportPublicationFlow';

import { checkPhotosBeforeContinue } from './photoPreapprovalGate';

export function usePhotoPreapprovalGate(studyId: number, onContinue: () => void) {
  const queryClient = useQueryClient();
  const checking = useRef(false);
  const [visible, setVisible] = useState(false);
  const [isChecking, setIsChecking] = useState(false);
  const reviewPhotos = useCallback(async () => {
    if (checking.current || visible) return;
    checking.current = true;
    setIsChecking(true);
    try {
      await checkPhotosBeforeContinue({
        load: () =>
          queryClient.fetchQuery({
            queryKey: photoPreapprovalQueryKey(studyId),
            queryFn: () => getPhotoPreapproval(studyId),
            staleTime: 0,
            retry: false,
          }),
        review: () => setVisible(true),
        continueVisit: onContinue,
      });
    } finally {
      checking.current = false;
      setIsChecking(false);
    }
  }, [onContinue, queryClient, studyId, visible]);

  return {
    visible,
    isChecking,
    reviewPhotos,
    cancel: () => setVisible(false),
    continueVisit: () => {
      setVisible(false);
      onContinue();
    },
  };
}
